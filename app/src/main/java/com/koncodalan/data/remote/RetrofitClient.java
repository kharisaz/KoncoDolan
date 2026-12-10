package com.koncodalan.data.remote;

import com.koncodalan.BuildConfig;
import com.koncodalan.util.Constants;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class RetrofitClient {

    private static final String OVERPASS_BASE_URL = Constants.OVERPASS_BASE_URL;
    private static final String PHOTON_BASE_URL = Constants.PHOTON_BASE_URL;
    private static final String OPEN_METEO_BASE_URL = "https://api.open-meteo.com/";

    private static final OkHttpClient sharedHttpClient = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build();

    // Client khusus pencarian cepat POI (cukup lega untuk Overpass agar semua ikon peta ikut terbaca)
    private static final OkHttpClient fastPoiHttpClient = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .build();

    private static AiApiService aiService;
    private static AiApiService osrmService;
    private static AiApiService nominatimService;
    private static AiApiService overpassService;
    private static AiApiService photonService;
    private static AiApiService openMeteoService;

    public static AiApiService getAiService() {
        if (aiService == null) {
            aiService = buildClient(BuildConfig.AI_BASE_URL).create(AiApiService.class);
        }
        return aiService;
    }

    public static AiApiService getOsrmService() {
        if (osrmService == null) {
            osrmService = buildClient(Constants.OSRM_BASE_URL).create(AiApiService.class);
        }
        return osrmService;
    }

    public static AiApiService getNominatimService() {
        if (nominatimService == null) {
            nominatimService = buildClient(Constants.NOMINATIM_BASE_URL, fastPoiHttpClient).create(AiApiService.class);
        }
        return nominatimService;
    }

    public static AiApiService getOverpassService() {
        if (overpassService == null) {
            overpassService = buildClient(OVERPASS_BASE_URL, fastPoiHttpClient).create(AiApiService.class);
        }
        return overpassService;
    }

    public static AiApiService getPhotonService() {
        if (photonService == null) {
            photonService = buildClient(PHOTON_BASE_URL, fastPoiHttpClient).create(AiApiService.class);
        }
        return photonService;
    }

    public static AiApiService getOpenMeteoService() {
        if (openMeteoService == null) {
            openMeteoService = buildClient(OPEN_METEO_BASE_URL, fastPoiHttpClient).create(AiApiService.class);
        }
        return openMeteoService;
    }

    private static Retrofit buildClient(String baseUrl) {
        return buildClient(baseUrl, sharedHttpClient);
    }

    private static Retrofit buildClient(String baseUrl, OkHttpClient client) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
    }
}
