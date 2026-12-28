package com.infusory.modelviewer

import android.content.Context
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One labelled part: the glTF node name Filament will expose, and the text to show for it. */
data class NodeLabel(val nodeName: String, val text: String)

/**
 * Reads only the JSON header chunk of a .glb (the binary mesh/animation data is left alone)
 * to pull out `nodes[].extras.prop`, per the task spec. This is independent of whatever
 * 3D engine renders the model, so it works even before the model has finished loading.
 */
object GlbLabelParser {

    private const val CHUNK_TYPE_JSON = 0x4E4F534A

    fun parseLabels(context: Context, assetPath: String): List<NodeLabel> {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        val magic = buffer.int
        require(magic == 0x46546C67) { "Not a .glb file: $assetPath" } // "glTF"
        buffer.int // version
        buffer.int // total length

        var json: JSONObject? = null
        while (buffer.remaining() >= 8) {
            val chunkLength = buffer.int
            val chunkType = buffer.int
            if (chunkType == CHUNK_TYPE_JSON) {
                val jsonBytes = ByteArray(chunkLength)
                buffer.get(jsonBytes)
                json = JSONObject(String(jsonBytes, Charsets.UTF_8))
                break
            } else {
                buffer.position(buffer.position() + chunkLength)
            }
        }

        val nodes = json?.optJSONArray("nodes") ?: return emptyList()
        val labels = mutableListOf<NodeLabel>()
        for (i in 0 until nodes.length()) {
            val node = nodes.getJSONObject(i)
            if (!node.has("name")) continue
            val name = node.getString("name")
            val extras = node.optJSONObject("extras") ?: continue
            if (!extras.has("prop")) continue
            val prop = extras.getString("prop")
            labels.add(NodeLabel(name, prop))
        }
        return labels
    }
}
