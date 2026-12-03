package edu.stevens.cs597.budgetgarden

data class PlantAppearance(
    val key: String,
    val drawableRes: Int,
    val labelRes: Int
)

object PlantCatalog {
    fun wiltedDrawable(key: String): Int = when (key) {
        "pink_flower" -> R.drawable.wilted_pink_flower
        "orange_flower" -> R.drawable.wilted_orange_flower
        "red_flower" -> R.drawable.wilted_red_flower
        else -> R.drawable.wilted_yellow_flower
    }

    val choices = listOf(
        PlantAppearance(
            "yellow_flower", R.drawable.yellow_flower,
            R.string.yellow_flower_description
        ),
        PlantAppearance(
            "pink_flower", R.drawable.pink_flower,
            R.string.pink_flower_description
        ),
        PlantAppearance(
            "orange_flower", R.drawable.orange_flower,
            R.string.orange_flower_description
        ),
        PlantAppearance(
            "red_flower", R.drawable.red_flower,
            R.string.red_flower_description
        )
    )

    // Older goals may use plant_default or another unrecognized icon key.
    fun fromKey(key: String): PlantAppearance =
        choices.firstOrNull { it.key == key } ?: choices.first()
}
