package com.infusory.modelviewer

/** The five bundled .glb assets the "Add model" sheet lists. */
data class CatalogEntry(val displayName: String, val assetPath: String)

object ModelCatalog {
    val entries = listOf(
        CatalogEntry("Light Bulb", "models/Bulb.glb"),
        CatalogEntry("Fiagena", "models/Fiagena.glb"),
        CatalogEntry("Lungs", "models/Lungs.glb"),
        CatalogEntry("Microscope", "models/Microscope.glb"),
        CatalogEntry("Solar System", "models/solarsystem.glb"),
    )
}
