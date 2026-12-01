package doorboard.core.repo

import doorboard.core.geo.BartStation
import doorboard.core.geo.BartStationsParser
import doorboard.core.geo.CensusGeocodeParser
import doorboard.core.geo.GeocodeResult
import doorboard.core.geo.LocationQuery
import doorboard.core.geo.OpenMeteoGeocodeParser
import doorboard.core.geo.Operator
import doorboard.core.geo.OperatorsParser
import doorboard.core.geo.StopLookup
import doorboard.core.net.HttpFetcher
import doorboard.core.net.HttpRequest
import doorboard.core.net.HttpResult
import doorboard.core.net.ParseException
import doorboard.core.ratelimit.Priority
import doorboard.core.ratelimit.RateLimiter
import java.time.Clock
import java.time.Duration

/** One-off lookups used by the setup wizard and settings screen. */
class SetupRepository(
    private val http: HttpFetcher,
    private val limiter: RateLimiter,
    private val cache: BodyCache,
    private val clock: Clock,
    private val transit: TransitRepository,
) {
    private val month = Duration.ofDays(30)

    /** 511 agencies. Also serves as the "Test" for a 511 key (one request, then cached). */
    suspend fun operators(key: String): Fetched<List<Operator>> = cachedFetch(
        cache = cache,
        cacheKey = "511:operators",
        clock = clock,
        http = http,
        request = { HttpRequest("https://api.511.org/transit/operators?api_key=${enc(key.trim())}&format=json", "511") },
        noKey = key.isBlank(),
        limiter = limiter,
        priority = Priority.BACKGROUND,
        parse = OperatorsParser::parse,
        freshFor = month,
    )

    /** Name of a stop and the lines serving it now, from one live StopMonitoring call. */
    suspend fun lookupStop(agency: String, stopCode: String): Fetched<StopLookup> {
        val r = transit.stop(agency.trim(), stopCode.trim())
        return Fetched(r.data?.let(StopLookup::from), r.fetchedAt, r.status, r.retryIn, r.httpCode)
    }

    suspend fun bartStations(bartKey: String): Fetched<List<BartStation>> = cachedFetch(
        cache = cache,
        cacheKey = "bart:stns",
        clock = clock,
        http = http,
        request = { HttpRequest("https://api.bart.gov/api/stn.aspx?cmd=stns&key=${enc(bartKey.trim())}&json=y", "bart") },
        noKey = bartKey.isBlank(),
        limiter = null,
        priority = Priority.BACKGROUND,
        parse = BartStationsParser::parse,
        freshFor = month,
    )

    /** Coordinates need no request; addresses go to the US Census, places/ZIPs to Open-Meteo. */
    suspend fun geocode(query: LocationQuery): Fetched<List<GeocodeResult>> {
        val now = clock.instant()
        val (url, parse) = when (query) {
            is LocationQuery.Coordinates ->
                return Fetched(listOf(GeocodeResult("%.4f, %.4f".format(query.latitude, query.longitude), query.latitude, query.longitude)), now, FetchStatus.FRESH)
            is LocationQuery.Address ->
                "https://geocoding.geo.census.gov/geocoder/locations/onelineaddress?address=${enc(query.text)}&benchmark=Public_AR_Current&format=json" to CensusGeocodeParser::parse
            is LocationQuery.Place ->
                "https://geocoding-api.open-meteo.com/v1/search?name=${enc(query.text)}&count=5&format=json" to OpenMeteoGeocodeParser::parse
        }
        return when (val r = http.get(HttpRequest(url, "geocode"))) {
            is HttpResult.Ok -> try {
                Fetched(parse(r.body), now, FetchStatus.FRESH)
            } catch (e: ParseException) {
                Fetched(null, null, FetchStatus.FAILED, httpCode = r.code)
            }
            is HttpResult.HttpError -> Fetched(null, null, FetchStatus.FAILED, httpCode = r.code)
            is HttpResult.NetworkError -> Fetched(null, null, FetchStatus.FAILED)
        }
    }

}
