package com.meteocool.weather

/**
 * The weather tools: rain status with Track this rain, the storm log, flash
 * to bang and the AR storm view. They are switched off: with [ENABLED] false
 * neither Settings nor the page's openAR message leads to any of them, and
 * the registration no longer asks the backend to log storms. Their code
 * stays, so turning this back on brings them back in Settings. The map's
 * weather tools menu is gone: its bell now mutes the alerts.
 */
object WeatherTools {
    const val ENABLED = false
}
