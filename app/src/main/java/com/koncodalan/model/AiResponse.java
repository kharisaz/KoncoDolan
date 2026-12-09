package com.koncodalan.model;

import androidx.annotation.Keep;
import com.google.gson.annotations.SerializedName;

@Keep
public class AiResponse {
    @SerializedName("reply_text")
    private String replyText;       // Teks balasan AI untuk dibacakan TTS

    @SerializedName("action_type")
    private String actionType;      // "NONE", "SUGGEST_TRANSIT", "ALERT_GROUP"

    @SerializedName("suggested_name")
    private String suggestedName;

    @SerializedName("suggested_lat")
    private double suggestedLat;

    @SerializedName("suggested_lng")
    private double suggestedLng;

    @SerializedName("category")
    private String category;        // "SPBU", "MASJID", "REST_AREA", dll.

    public AiResponse() {}

    public String getReplyText() { return replyText; }
    public void setReplyText(String replyText) { this.replyText = replyText; }

    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }

    public String getSuggestedName() { return suggestedName; }
    public void setSuggestedName(String suggestedName) { this.suggestedName = suggestedName; }

    public double getSuggestedLat() { return suggestedLat; }
    public void setSuggestedLat(double suggestedLat) { this.suggestedLat = suggestedLat; }

    public double getSuggestedLng() { return suggestedLng; }
    public void setSuggestedLng(double suggestedLng) { this.suggestedLng = suggestedLng; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
}