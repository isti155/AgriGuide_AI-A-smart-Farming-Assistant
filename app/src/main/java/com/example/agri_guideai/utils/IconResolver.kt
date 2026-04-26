package com.example.agri_guideai.utils

import com.example.agri_guideai.R

fun resolveIcon(name: String): Int {
    return when (name.lowercase()) {

        // field preparation tasks
        "field_prep", "land_prep", "plough" ->
            R.drawable.ic_leaf

        // sowing / planting tasks
        "sowing", "planting", "seedling" ->
            R.drawable.ic_leaf

        // irrigation tasks
        "irrigation", "water" ->
            R.drawable.ic_weather

        // harvest tasks
        "harvest" ->
            R.drawable.ic_harvest

        // fertilizer tasks
        "fert", "fertilizer" ->
            R.drawable.ic_warning

        // pest control
        "pest" ->
            R.drawable.ic_warning

        // generic fallback
        else -> R.drawable.ic_leaf
    }
}
