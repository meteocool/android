package com.meteocool.preferences

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.meteocool.R
import com.meteocool.ui.components.ActionRow
import com.meteocool.ui.components.ContentWidth
import com.meteocool.ui.components.GroupBlock
import com.meteocool.ui.components.GroupFooter

private class DataSource(val name: String, @param:StringRes val detail: Int, val url: String)

/**
 * The app hides the web map's attribution, so this list is the only
 * credit. Keep it in step with core's layers/attributions.ts and the
 * imprint's #data section.
 */
private val DATA_SOURCES = listOf(
    DataSource("© Deutscher Wetterdienst (DWD)", R.string.source_dwd, "https://www.dwd.de/EN/service/copyright/copyright_node.html"),
    DataSource("© MeteoSwiss", R.string.source_meteoswiss, "https://opendatadocs.meteoswiss.ch/general/terms-of-use"),
    DataSource("© Météo-France", R.string.source_meteofrance, "https://www.etalab.gouv.fr/licence-ouverte-open-licence/"),
    DataSource("© Český hydrometeorologický ústav (ČHMÚ)", R.string.source_chmi, "https://www.chmi.cz/o-chmu/caste-dotazy-faq/open-data"),
    DataSource("© IMGW-PIB", R.string.source_imgw, "https://danepubliczne.imgw.pl/regulations"),
    DataSource("© Royal Meteorological Institute of Belgium (RMI)", R.string.source_rmi, "https://opendata.meteo.be/termsandconditions"),
    DataSource("© Vlaamse Milieumaatschappij (VMM)", R.string.source_vmm, "https://creativecommons.org/licenses/by/4.0/"),
    DataSource("© Slovenský hydrometeorologický ústav (SHMÚ)", R.string.source_shmu, "https://opendata.shmu.sk/README.txt"),
    DataSource("© Lietuvos hidrometeorologijos tarnyba prie Aplinkos ministerijos (LHMT)", R.string.source_lhmt, "https://api.meteo.lt/"),
    DataSource("© Keskkonnaagentuur (Estonian Environment Agency)", R.string.source_kaur, "https://keskkonnaportaal.ee/et/avaandmed/meteoroloogiliste-radarite-andmestik"),
    DataSource("© Met Éireann", R.string.source_met_eireann, "https://www.met.ie/about-us/specialised-services/open-data"),
    DataSource("© Državni hidrometeorološki zavod (DHMZ)", R.string.source_dhmz, "https://klima.hr/razno/katalog_i_cjenikDHMZ.pdf"),
    DataSource("© Danish Meteorological Institute (DMI)", R.string.source_dmi, "https://www.dmi.dk/friedata/dokumentation/terms-of-use"),
    DataSource("© Koninklijk Nederlands Meteorologisch Instituut (KNMI)", R.string.source_knmi, "https://creativecommons.org/licenses/by/4.0/"),
    DataSource("© Finnish Meteorological Institute (FMI)", R.string.source_fmi, "https://en.ilmatieteenlaitos.fi/open-data-licence"),
    DataSource("© Swedish Meteorological and Hydrological Institute (SMHI)", R.string.source_smhi, "https://www.smhi.se/data/om-smhis-data/villkor-for-anvandning"),
    DataSource("© Norwegian Meteorological Institute (MET Norway)", R.string.source_met_norway, "https://www.met.no/en/free-meteorological-data/Licensing-and-crediting"),
    DataSource("EUMETNET Open Radar Data", R.string.source_eumetnet, "https://eumetnet.github.io/openradardata-documentation/"),
    DataSource("NOAA/NWS, NOAA/NSSL MRMS", R.string.source_noaa, "https://www.weather.gov/disclaimer"),
    // MRMS takes in Canada's radars; NOAA's terms give the credit's wording, so its sentence stays in English everywhere.
    DataSource("Environment Canada", R.string.source_environment_canada, "https://www.canada.ca/en/environment-climate-change.html"),
    DataSource("© EUMETNET", R.string.source_stations, "https://creativecommons.org/licenses/by/4.0/"),
    DataSource("© Blitzortung.org", R.string.source_blitzortung, "https://www.blitzortung.org/en/contact.php"),
    DataSource("EUMETSAT · KNMI", R.string.source_eumetsat, "https://creativecommons.org/licenses/by/4.0/"),
    DataSource("© Open-Meteo.com", R.string.source_openmeteo, "https://open-meteo.com/en/licence"),
    DataSource("© OpenStreetMap contributors", R.string.source_osm, "https://www.openstreetmap.org/copyright"),
    DataSource("© Protomaps", R.string.source_protomaps, "https://protomaps.com"),
    DataSource("VersaTiles", R.string.source_versatiles, "https://versatiles.org/sources/"),
    DataSource("© Mapterhorn", R.string.source_mapterhorn, "https://mapterhorn.com/attribution"),
    DataSource("matplotlib", R.string.source_matplotlib, "https://creativecommons.org/publicdomain/zero/1.0/"),
    DataSource("Freepik", R.string.source_freepik, "https://www.freepik.com"),
    DataSource("Vitaly Gorbachev · Freepik", R.string.source_gorbachev, "https://www.freepik.com/author/vitaly-gorbachev"),
    DataSource("izcyk · Sketchfab", R.string.source_aircraft, "https://sketchfab.com/3d-models/airbus-a320-lufthansa-with-cockpit-interior-3752efaa49d24f7096c0024dc8a9c26c"),
)

/** The data sources and their licences, a page of Settings. Each opens its terms in the browser. */
@Composable
fun DataSourcesPage(padding: PaddingValues, onOpen: (String) -> Unit) {
    LazyColumn(
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(DATA_SOURCES) { index, source ->
            GroupBlock(index, DATA_SOURCES.size, Modifier.widthIn(max = ContentWidth)) {
                ActionRow(source.name, stringResource(source.detail)) { onOpen(source.url) }
            }
        }
        item { GroupFooter(stringResource(R.string.data_sources_footer), Modifier.widthIn(max = ContentWidth)) }
    }
}
