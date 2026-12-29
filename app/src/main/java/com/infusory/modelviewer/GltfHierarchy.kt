package com.infusory.modelviewer

import com.google.android.filament.Engine
import com.google.android.filament.gltfio.FilamentInstance

/**
 * Preserves a glTF's node hierarchy across [io.github.sceneview.node.ModelNode] creation.
 *
 * SceneView 1.2.6 re-parents every mesh directly under the model root, which drops the
 * transforms of any nodes in between. Models whose meshes sit under scaled or rotated parents
 * then render at the wrong size and place (often far outside the view). Capturing each entity's
 * parent and local transform beforehand and restoring them afterwards undoes that, and keeps
 * animations on parent nodes working.
 */
class GltfHierarchy private constructor(engine: Engine, private val links: List<Link>) {

    private class Link(val entity: Int, val parent: Int, val local: FloatArray)

    private val transforms = engine.transformManager

    fun restore() {
        for (link in links) {
            val instance = transforms.getInstance(link.entity)
            transforms.setParent(instance, transforms.getInstance(link.parent))
            transforms.setTransform(instance, link.local)
        }
    }

    companion object {
        fun capture(engine: Engine, model: FilamentInstance): GltfHierarchy {
            val transforms = engine.transformManager
            val links = model.entities.filter { it != model.root }.mapNotNull { entity ->
                val instance = transforms.getInstance(entity)
                val parent = if (instance != 0) transforms.getParent(instance) else 0
                if (parent == 0) null
                else Link(entity, parent, transforms.getTransform(instance, FloatArray(16)))
            }
            return GltfHierarchy(engine, links)
        }
    }
}
