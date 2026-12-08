package com.koncodalan.data.remote;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koncodalan.model.AiResponse;
import java.util.Map;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface AiApiService {

    // Mini-Backend AI Co-Pilot
    @POST("ask-copilot")
    Call<AiResponse> askCopilot(@Body Map<String, Object> payload);

    @POST("find-transit")
    Call<AiResponse> findTransit(@Body Map<String, Object> payload);

    // OSRM Routing (format coords: "lng1,lat1;lng2,lat2;...")
    @GET("route/v1/driving/{coords}")
    Call<JsonObject> getOsrmRoute(
            @Path("coords") String coords,
            @Query("overview") String overview,
            @Query("geometries") String geometries
    );

    // Nominatim Geocoding (pencarian alamat)
    @GET("search")
    Call<JsonArray> searchPlace(
            @Header("User-Agent") String userAgent,
            @Query("q") String query,
            @Query("format") String format,
            @Query("limit") int limit
    );
}