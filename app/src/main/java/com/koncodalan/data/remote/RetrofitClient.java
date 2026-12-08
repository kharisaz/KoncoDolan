package com.koncodalan.data.remote;

import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class RetrofitClient {

    // Ganti dengan IP laptop / URL ngrok saat demo mini-backend di HP fisik
    private static final String AI_BASE_URL = "http://10.0.2.2:8000/";
    private static final String OSRM_BASE_URL = "https://router.project-osrm.org/";
    private static final String NOMINATIM_BASE_URL = "https://nominatim.openstreetmap.org/";

    private static final OkHttpClient sharedHttpClient = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build();

    private static AiApiService aiService;
    private static AiApiService osrmService;
    private static AiApiService nominatimService;

    public static AiApiService getAiService() {
        if (aiService == null) {
            aiService = buildClient(AI_BASE_URL).create(AiApiService.class);
        }
        return aiService;
    }

    public static AiApiService getOsrmService() {
        if (osrmService == null) {
            osrmService = buildClient(OSRM_BASE_URL).create(AiApiService.class);
        }
        return osrmService;
    }

    public static AiApiService getNominatimService() {
        if (nominatimService == null) {
            nominatimService = buildClient(NOMINATIM_BASE_URL).create(AiApiService.class);
        }
        return nominatimService;
    }

    private static Retrofit buildClient(String baseUrl) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(sharedHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
    }
}
