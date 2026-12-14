package com.meteocool.weather

/**
 * The weather tools: rain status, the storm log, flash
 * to bang and the AR storm view. They are switched off: with [ENABLED] false
 * neither Settings nor the page's openAR message leads to any of them, and
 * the registration no longer asks the backend to log storms. Their code
 * stays, so turning this back on brings them back in Settings; the AR storm
 * view then also needs the CAMERA permission back in the manifest. The map's
 * weather tools menu is gone: its bell now mutes the alerts. Track this rain
 * is removed outright, with its data-sync foreground service, which Play
 * would only accept with a declaration and a video.
 */
object WeatherTools {
    const val ENABLED = false
}
