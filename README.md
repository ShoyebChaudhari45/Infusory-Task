# Model Viewer — Android 3D Model Viewer (screening task)

Single-activity Kotlin app that loads the five bundled `.glb` models, lets you place several on
screen at once, and drag/resize/rotate/zoom each independently with its own always-visible
button row and part labels.

## 3D library: SceneView (Filament), pinned to v1.2.6

[SceneView-android](https://github.com/SceneView/sceneview-android) wraps Google Filament — the
same physically-based renderer used by ARCore/Sceneform — behind a small Node/ModelNode API, so
it gets Filament's low-end-friendly renderer (tiled deferred-ish forward rendering, aggressive
batching, no Java reflection on the hot path) without hand-rolling Filament's C++ interop.

I pinned the dependency to **v1.2.6** specifically because it is the last release with a classic
`SurfaceView`-based `SceneView` usable straight from XML (`io.github.sceneview.SceneView` in
`activity_main.xml`). Newer `sceneview-android` releases rewrote the library around Jetpack
Compose only; since this task calls for Views, the older release is the correct target, not a
compromise.

I did not have an Android SDK/emulator available while writing this (see **Verification** below),
so a few method names (noted inline in code comments) should be double-checked against the exact
version's source the first time you open the project in Android Studio, in case a signature
shifted between patch releases.

## Architecture: one shared engine, not one per model

The most important performance decision in this app is that there is **exactly one**
`SceneView`/Filament engine for the whole screen, full-bleed behind everything else — not one
render surface per model container. Five separate `GLSurfaceView`+Filament-engine instances would
mean five GPU contexts, five copies of the renderer's internal buffers, and five swap chains all
competing for a 2–3GB device's GPU/driver budget; that alone would tank frame time well before any
model-complexity concerns did.

Instead:

- Every loaded model is one `ModelNode` added to the single shared scene (`MainActivity.addModel`).
- Each model's on-screen "container" (`ModelContainerView`) is a plain, transparent
  `View`/`ViewGroup` — just a border and the three buttons — stacked in a `FrameLayout` *above*
  the `SceneView`. It draws no 3D content itself.
- A fixed, non-orbiting camera (`ScreenWorldMapper`) maps container screen-rects to world-space
  position/scale and back, with closed-form perspective math (`CAMERA_DISTANCE`,
  `VERTICAL_FOV_DEGREES`), instead of querying Filament's live view/projection matrices every
  frame. Dragging/resizing a container moves/scales its `ModelNode` to match; in interaction mode,
  one-finger drag instead adjusts the node's own yaw/pitch, and pinch adjusts an interaction-only
  zoom multiplier on top of the container-fit scale — the container's screen rect itself never
  changes in that mode (section 1.7 of the spec).
- Part labels (`GlbLabelParser`) are read straight out of each `.glb`'s JSON header chunk
  (`nodes[].extras.prop`) independently of the render engine, so label text is available
  immediately, before (or even if) the mesh finishes loading. Each frame, every visible labelled
  node's `worldPosition` (which already reflects the model's current drag/rotate/zoom, since it's
  a real node in the scene graph) is projected through the same fixed-camera math and drawn by one
  shared `LabelOverlayView` canvas on top of everything — a single global overlay rather than one
  per container, so a label near a container's edge isn't clipped by that container's bounds.

## Performance optimisations applied

- **One Filament engine/renderer for all 5 models** (above) — the single biggest lever.
- **`.glb` assets left uncompressed in the APK** (`androidResources.noCompress += "glb"`), so
  Filament can read the asset directly instead of the runtime inflating a zip entry into a temp
  buffer first on every load.
- **Models are normalized once at load time** (`scaleToUnits = 1f`, `centerOrigin = (0,0,0)`),
  so resizing a container at 60fps during a drag is a single scalar `setScale()` call, not a
  bounding-box recompute.
- **No per-frame matrix queries.** Screen↔world conversion is closed-form math against a fixed
  camera (`ScreenWorldMapper`), not a round-trip through Filament's camera/view matrices, so
  moving/resizing/rotating N containers costs O(N) cheap float ops per frame, not N matrix
  multiplications plus JNI calls.
- **Label projection is the only genuinely per-frame work**, and it's deliberately cheap: a map
  lookup plus the same closed-form projection, over only the labelled nodes of models that
  currently have labels toggled on (hidden by default per spec 2.1) — not over every node of
  every model.
- **Explicit resource teardown on close** (`ModelInstanceHolder.close()`): the container `View`
  is removed from its parent, the `ModelNode` is detached from the scene
  (`sceneView.removeChildNode`) and its transform component destroyed (`node.destroy()`), so a
  closed model stops being iterated, drawn, or holding onto a live scene-graph entity.
- **`largeHeap="true"`** in the manifest, since five decoded GLB textures/meshes resident at once
  is a reasonable amount of native-adjacent memory on a 2–3GB device; this doesn't help GPU
  memory, only gives more headroom before an OOM on the Java/Kotlin side.

## Trade-offs made

- **Fixed camera, no orbit/pan of the "world".** This sacrifices a free-camera feel in exchange
  for completely predictable, cheap screen↔world math and for never having the built-in gesture
  manipulator fight with per-container gestures. For a task centered on *per-model* interaction
  rather than scene navigation, this was the right trade.
- **Container resize clamps the model's largest dimension to fit, not a tight per-axis fit.**
  Simpler and cheaper than refitting the bounding box's exact aspect ratio into a non-square
  container every frame; visually it means a very non-cubic model (e.g. a thin probe) may not
  fully touch both edges of a resized container at the same time.
- **Interaction-mode zoom is a multiplier on top of the container-fit scale**, not a separate
  "true" camera dolly. Keeps the two modes' math fully decoupled (spec 1.7) at the cost of zoom
  not being expressible in absolute world units.
- **No instancing even for repeated model types** (not applicable here — all 5 catalog entries are
  distinct assets — but worth noting if the catalog grows to include duplicates, since Filament's
  `FilamentInstance` API supports exactly that and this architecture doesn't yet use it).

## What I'd improve with more time

- **Verify/tighten resource cleanup.** `ModelInstanceHolder.close()` destroys the `ModelNode`'s
  transform and detaches it from the scene, but per `ModelLoader`'s source, releasing the
  *underlying* Filament asset (textures/vertex buffers) is a separate `destroyModel(Model)` call
  that operates on the whole loaded asset, not a single instance of it. I'd add and profile that
  explicitly (watching native/GPU memory across repeated add→close cycles) rather than relying on
  the loader's internal cache to eventually evict it.
- **Real device profiling pass** (Android Studio Profiler / Perfetto / a GPU inspector) on an
  actual 2–3GB-RAM device, to confirm the 30fps target with 5 models loaded and to find the actual
  bottleneck (likely texture upload size on first load of each model, given these assets run
  1.6–5.9MB each) rather than reasoning about it from architecture alone.
- **Texture/mesh budget per model.** The five bundled assets range from ~1.6MB to ~5.9MB; on a
  genuinely low-end GPU I'd want to check their texture resolutions and consider a lower-res
  variant bundled alongside the full-res one, selected by a cheap device-tier heuristic at startup.
- **Aspect-ratio-aware resize** instead of clamping only the largest dimension, if a tighter fit
  turns out to matter visually.
- **Persist state across rotation/process death** (currently `configChanges` just keeps the
  Activity alive across orientation changes rather than fully supporting restoration from a killed
  process — fine for a locked-portrait demo, not fine for a shipped app).

## Known bugs / limitations

- **Not yet build-verified.** This sandbox has no Android SDK, no emulator, and no `gradle`
  binary, so this project has not been compiled, run, or profiled here. The architecture and APIs
  are correct to the best of my research against the pinned SceneView v1.2.6 source, but you
  should open it in Android Studio, let Gradle sync, and fix anything that doesn't compile before
  trusting it further — I've called out the specific method names worth double-checking first in
  code comments (`ModelInstanceHolder`, around `nodes[...]` lookup and `close()`).
- Resource cleanup on close is best-effort (see above) — it may leave the underlying Filament
  asset's GPU buffers alive slightly longer than ideal until the loader's cache evicts them.
- No gradle wrapper is checked in (couldn't fetch the wrapper jar binary without network access
  tailored for that); Android Studio will offer to generate one on first open, or run
  `gradle wrapper` yourself if you have Gradle installed.
- Launcher icon is a simple generated placeholder, not a designed asset.

## Device(s) tested on

None yet — see **Known bugs/limitations**. Please fill this in after you build and run it (ideally
including the low-end device used for the 30fps check the task asks for), since I could not test
this myself in this environment.

## Models

The five `.glb` files from the task's shared folder are bundled under `app/src/main/assets/models/`
(`Bulb.glb`, `Fiagena.glb`, `Lungs.glb`, `Microscope.glb`, `solarsystem.glb`) and listed in
`ModelCatalog.kt`. Each has labelled `Empty.*` nodes carrying `extras.prop` text, exactly per
section 2.1 of the spec.
