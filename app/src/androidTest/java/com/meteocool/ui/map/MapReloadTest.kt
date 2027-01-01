package com.meteocool.ui.map

import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meteocool.location.MeteocoolLocation
import com.meteocool.ui.map.MapViewModel.LocationButtonState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** What a page that reloads itself, as core's service worker makes it, is told about the position. */
@RunWith(AndroidJUnit4::class)
class MapReloadTest {
    @get:Rule val map = MapPageRule(PAGE)
    private val viewModel get() = map.viewModel

    @Test fun centresAgainOnTheLastFix() {
        locate()
        reload()
        assertEquals(listOf("48.1,11.5,false,true"), updates(1))
        // Once: later fixes only move the dot.
        map.onMain { deliver(fix(48.2)) }
        assertEquals("48.2,11.5,false,false", updates(2).last())
    }

    @Test fun zoomsAgainWithAutoZoom() {
        locate()
        map.onMain { viewModel.prefs.mapZoom = true }
        reload()
        assertEquals(listOf("48.1,11.5,true,true"), updates(1))
    }

    @Test fun zoomsAgainWhileFollowing() {
        locate()
        map.onMain {
            viewModel.autoFocus = true
            viewModel.setButtonState(LocationButtonState.TRACKING)
        }
        reload()
        assertEquals(listOf("48.1,11.5,true,true"), updates(1))
    }

    @Test fun anOldFixIsNotCentredOn() {
        locate(fix(48.1, ageMinutes = 10))
        reload()
        map.onMain { deliver(fix(48.2)) }
        assertEquals(listOf("48.2,11.5,false,true"), updates(1))
    }

    @Test fun staysWhereALinkPlacedTheView() {
        locate()
        map.onMain { viewModel.openLink("?view=50,8,9") }
        reload()
        map.onMain { deliver(fix(48.2)) }
        assertEquals(listOf("48.2,11.5,false,false"), updates(1))
    }

    @Test fun theFlightPageIsNotCentred() {
        locate()
        map.js("location.hash = '#meteoair'")
        reload()
        map.onMain { deliver(fix(48.2)) }
        assertEquals(listOf("48.2,11.5,false,false"), updates(1))
    }

    @Test fun thePlainMapIsCentredWhateverLinkWasOpenBefore() {
        locate()
        map.onMain { viewModel.openLink("?view=50,8,9") }
        map.onMain { viewModel.reloadMap() }
        map.awaitPage(2)
        assertEquals(listOf("48.1,11.5,false,true"), updates(1))
    }

    /** The location button on, and its first fix already spent on the page that is up. */
    private fun locate(fix: MeteocoolLocation = fix(48.1)) {
        map.onMain {
            viewModel.setButtonState(LocationButtonState.ACTIVE)
            deliver(fix)
            viewModel.autoFocusOnce = false
            viewModel.zoomOnce = false
        }
    }

    private fun fix(latitude: Double, ageMinutes: Long = 0) = MeteocoolLocation(
        latitude, 11.5, -1.0, 15f, -1f, -1f, -1f, System.currentTimeMillis() - ageMinutes * 60_000,
        SystemClock.elapsedRealtimeNanos() - TimeUnit.MINUTES.toNanos(ageMinutes),
    )

    private fun deliver(fix: MeteocoolLocation) {
        (viewModel.fixes as MutableLiveData<MeteocoolLocation>).value = fix
    }

    private fun reload() {
        map.js("location.reload()")
        map.awaitPage(2)
    }

    /** The updateLocation() calls of the page that is up, once there are [count]. */
    private fun updates(count: Int): List<String> {
        map.await { map.js("window.updates.length").toInt() >= count }
        return map.js("window.updates.join(';')").trim('"').split(';')
    }

    companion object {
        private const val PAGE = """<!doctype html><div id="map"></div>
<script>
window.updates=[];
window.lm={updateLocation:(lat,lon,accuracy,zoom,focus)=>window.updates.push([lat,lon,zoom,focus].join())};
window.openLink=()=>{};
</script>"""
    }
}
