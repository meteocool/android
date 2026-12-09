package com.meteocool.weather

/**
 * The weather tools: rain status with Track this rain, the storm log, flash
 * to bang and the AR storm view. They are switched off: with [ENABLED] false
 * the map's menu, Settings and the page's openAR message lead to none of
 * them, and the registration no longer asks the backend to log storms. Their
 * code stays, so turning this back on brings them back as they were.
 */
object WeatherTools {
    const val ENABLED = false
}
