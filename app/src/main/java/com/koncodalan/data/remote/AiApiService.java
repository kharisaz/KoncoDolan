package com.koncodalan.data.remote;

import androidx.annotation.Nullable;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koncodalan.model.AiResponse;
import java.util.Map;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Field;
import retrofit2.http.FormUrlEncoded;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface AiApiService {

    // Mini-Backend AI Co-Pilot (menyertakan Bearer Firebase ID Token bila user login)
    @POST("ask-copilot")
    Call<AiResponse> askCopilot(
            @Nullable @Header("Authorization") String authorization,
            @Body Map<String, Object> payload
    );

    @POST("api/convoy-briefing")
    Call<JsonObject> requestConvoyBriefing(
            @Nullable @Header("Authorization") String authorization,
            @Body Map<String, Object> payload
    );

    @POST("api/trip-debrief")
    Call<JsonObject> requestTripDebrief(
            @Nullable @Header("Authorization") String authorization,
            @Body Map<String, Object> payload
    );

    // OSRM Routing (format coords: "lng1,lat1;lng2,lat2;...", steps=true untuk instruksi belok)
    @GET("route/v1/driving/{coords}")
    Call<JsonObject> getOsrmRoute(
            @Path("coords") String coords,
            @Query("overview") String overview,
            @Query("geometries") String geometries,
            @Query("steps") boolean steps
    );

    // Overpass API langsung untuk pencarian POI (SPBU, Masjid, Rest Area, Bengkel) paling dekat
    @FormUrlEncoded
    @POST("interpreter")
    Call<JsonObject> queryOverpass(
            @Header("User-Agent") String userAgent,
            @Field("data") String overpassQuery
    );

    // Nominatim Geocoding dengan bias viewbox + extratags untuk detail fasilitas/jam buka
    @GET("search")
    Call<JsonArray> searchPlacesNear(
            @Header("User-Agent") String userAgent,
            @Query("q") String query,
            @Query("format") String format,
            @Query("limit") int limit,
            @Nullable @Query("viewbox") String viewbox,
            @Nullable @Query("bounded") Integer bounded,
            @Nullable @Query("countrycodes") String countrycodes,
            @Query("extratags") int extratags,
            @Query("addressdetails") int addressdetails
    );

    // Nominatim Reverse Geocoding (untuk Long-Press Drop Pin di peta)
    @GET("reverse")
    Call<JsonObject> reverseGeocode(
            @Header("User-Agent") String userAgent,
            @Query("lat") double lat,
            @Query("lon") double lon,
            @Query("format") String format,
            @Query("addressdetails") int addressdetails
    );

    // Photon Komoot Autocomplete (cepat untuk search-as-you-type berbasis OSM)
    @GET("api/")
    Call<JsonObject> autocompletePhoton(
            @Header("User-Agent") String userAgent,
            @Query("q") String query,
            @Query("lat") double lat,
            @Query("lon") double lon,
            @Query("limit") int limit
    );

    // Open-Meteo cuaca real-time langsung (gratis, tanpa API key — fallback jika backend-ai tidak aktif)
    @GET("v1/forecast")
    Call<JsonObject> getOpenMeteoCurrentWeather(
            @Query("latitude") double latitude,
            @Query("longitude") double longitude,
            @Query("current") String current
    );
}
