package com.meteocool.preferences

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.meteocool.R

/**
 * The data sources and their licences, a page of their own under Settings,
 * like [LicencesFragment]. Each opens its terms in the browser.
 */
class DataSourcesFragment : PreferenceFragmentCompat() {

    private class DataSource(val name: String, @param:StringRes val detail: Int, val url: String)

    private companion object {
        /**
         * The app hides the web map's attribution, so this list is the only
         * credit. Keep it in step with core's layers/attributions.ts and the
         * imprint's #data section.
         */
        val DATA_SOURCES = listOf(
            DataSource("© Deutscher Wetterdienst (DWD)", R.string.source_dwd, "https://www.dwd.de/EN/service/copyright/copyright_node.html"),
            DataSource("© MeteoSwiss", R.string.source_meteoswiss, "https://opendatadocs.meteoswiss.ch/general/terms-of-use"),
            DataSource("© Météo-France", R.string.source_meteofrance, "https://www.etalab.gouv.fr/licence-ouverte-open-licence/"),
            DataSource("© Český hydrometeorologický ústav (ČHMÚ)", R.string.source_chmi, "https://www.chmi.cz/o-chmu/caste-dotazy-faq/open-data"),
            DataSource("© IMGW-PIB", R.string.source_imgw, "https://danepubliczne.imgw.pl/regulations"),
            DataSource("© RMI", R.string.source_rmi, "https://opendata.meteo.be/termsandconditions"),
            DataSource("© VMM", R.string.source_vmm, "https://creativecommons.org/licenses/by/4.0/"),
            DataSource("© SHMÚ", R.string.source_shmu, "https://opendata.shmu.sk/README.txt"),
            DataSource("© LHMT", R.string.source_lhmt, "https://api.meteo.lt/"),
            DataSource("© Keskkonnaagentuur", R.string.source_kaur, "https://keskkonnaportaal.ee/et/avaandmed/meteoroloogiliste-radarite-andmestik"),
            DataSource("© Met Éireann", R.string.source_met_eireann, "https://www.met.ie/about-us/specialised-services/open-data"),
            DataSource("© DHMZ", R.string.source_dhmz, "https://klima.hr/razno/katalog_i_cjenikDHMZ.pdf"),
            DataSource("© DMI", R.string.source_dmi, "https://www.dmi.dk/friedata/dokumentation/terms-of-use"),
            DataSource("© KNMI", R.string.source_knmi, "https://creativecommons.org/licenses/by/4.0/"),
            DataSource("© FMI", R.string.source_fmi, "https://en.ilmatieteenlaitos.fi/open-data-licence"),
            DataSource("© SMHI", R.string.source_smhi, "https://www.smhi.se/data/om-smhis-data/villkor-for-anvandning"),
            DataSource("© MET Norway", R.string.source_met_norway, "https://www.met.no/en/free-meteorological-data/Licensing-and-crediting"),
            DataSource("EUMETNET Open Radar Data", R.string.source_eumetnet, "https://eumetnet.github.io/openradardata-documentation/"),
            DataSource("NOAA/NWS, NOAA/NSSL MRMS", R.string.source_noaa, "https://www.weather.gov/disclaimer"),
            // MRMS takes in Canada's radars; NOAA's terms give the credit's wording, so its sentence stays in English everywhere.
            DataSource("Environment Canada", R.string.source_environment_canada, "https://www.canada.ca/en/environment-climate-change.html"),
            DataSource("© Blitzortung.org", R.string.source_blitzortung, "https://www.blitzortung.org/en/contact.php"),
            DataSource("© Open-Meteo.com", R.string.source_openmeteo, "https://open-meteo.com/en/licence"),
            DataSource("© OpenStreetMap contributors", R.string.source_osm, "https://www.openstreetmap.org/copyright"),
            DataSource("© Protomaps", R.string.source_protomaps, "https://protomaps.com"),
            DataSource("© Mapterhorn", R.string.source_mapterhorn, "https://mapterhorn.com/attribution"),
            DataSource("Freepik", R.string.source_freepik, "https://www.freepik.com"),
            DataSource("Vitaly Gorbachev · Freepik", R.string.source_gorbachev, "https://www.freepik.com/author/vitaly-gorbachev"),
        )
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = preferenceManager.context
        val screen = preferenceManager.createPreferenceScreen(context)
        preferenceScreen = screen
        DATA_SOURCES.forEach { source ->
            screen.addPreference(Preference(context).apply {
                title = source.name
                setSummary(source.detail)
                isIconSpaceReserved = false
                isSingleLineTitle = false
                setOnPreferenceClickListener { open(source.url) }
            })
        }
        screen.addPreference(Preference(context).apply {
            layoutResource = R.layout.preference_footer
            setSummary(R.string.data_sources_footer)
            isSelectable = false
        })
    }

    private fun open(url: String): Boolean {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (e: ActivityNotFoundException) {
            // Nothing on the device opens it; nothing to do.
        }
        return true
    }
}
