import express from "express";
import cors from "cors";
import dotenv from "dotenv";
import { GoogleGenAI } from "@google/genai";

dotenv.config();

const app = express();
app.use(cors());
app.use(express.json());

const PORT = process.env.PORT || 8000;
const GEMINI_MODEL = process.env.GEMINI_MODEL || "gemini-2.5-flash";
const OVERPASS_URL =
  process.env.OVERPASS_API_URL || "https://overpass-api.de/api/interpreter";

const ai = new GoogleGenAI({ apiKey: process.env.GEMINI_API_KEY });

const CATEGORY_OSM_TAG = {
  SPBU: '["amenity"="fuel"]',
  MASJID: '["amenity"="place_of_worship"]["religion"="muslim"]',
  REST_AREA: '["amenity"~"restaurant|cafe|fast_food"]',
  BENGKEL: '["shop"~"car_repair|motorcycle_repair"]',
};

const CATEGORY_NOMINATIM_QUERY = {
  SPBU: "SPBU",
  MASJID: "Masjid",
  REST_AREA: "Restoran",
  BENGKEL: "Bengkel",
};

function isValidCoord(lat, lng) {
  return (
    typeof lat === "number" &&
    typeof lng === "number" &&
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    lat >= -90 &&
    lat <= 90 &&
    lng >= -180 &&
    lng <= 180
  );
}

function haversineMeters(lat1, lng1, lat2, lng2) {
  const R = 6371000;
  const toRad = (deg) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

async function queryNominatimNearest(normCategory, lat, lng) {
  const keyword = CATEGORY_NOMINATIM_QUERY[normCategory] || "SPBU";
  const delta = 0.045; // ~5 km bounding box
  const viewbox = `${lng - delta},${lat + delta},${lng + delta},${lat - delta}`;
  const url =
    `https://nominatim.openstreetmap.org/search?q=${encodeURIComponent(keyword)}` +
    `&format=json&limit=5&bounded=1&viewbox=${encodeURIComponent(viewbox)}`;

  try {
    const res = await fetch(url, {
      headers: { "User-Agent": "KoncoDalanApp/1.0 (koncodalan-backend)" },
      signal: AbortSignal.timeout(6000),
    });
    const items = await res.json();
    if (Array.isArray(items) && items.length > 0) {
      const candidates = items
        .map((item) => {
          const elLat = parseFloat(item.lat);
          const elLng = parseFloat(item.lon);
          if (!isValidCoord(elLat, elLng)) return null;
          const shortName = (item.display_name || `${normCategory} Terdekat`).split(",")[0].trim();
          return {
            name: shortName,
            lat: elLat,
            lng: elLng,
            distanceMeters: Math.round(haversineMeters(lat, lng, elLat, elLng)),
          };
        })
        .filter(Boolean)
        .sort((a, b) => a.distanceMeters - b.distanceMeters);

      if (candidates.length > 0) {
        return candidates[0];
      }
    }
  } catch (err) {
    console.error("Nominatim fallback error:", err.message);
  }
  return null;
}

async function queryOverpassNearest(category, lat, lng) {
  const normCategory = (category || "SPBU").toUpperCase();
  const tag = CATEGORY_OSM_TAG[normCategory] || CATEGORY_OSM_TAG.SPBU;
  const query = `
    [out:json][timeout:6];
    (
      node${tag}(around:5000,${lat},${lng});
      way${tag}(around:5000,${lat},${lng});
    );
    out center 8;
  `;

  try {
    const res = await fetch(OVERPASS_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ data: query }),
      signal: AbortSignal.timeout(5500),
    });
    const data = await res.json();
    const elements = data.elements || [];

    if (elements.length > 0) {
      const candidates = elements
        .map((el) => {
          const elLat = el.lat ?? el.center?.lat;
          const elLng = el.lon ?? el.center?.lon;
          if (!isValidCoord(elLat, elLng)) return null;
          return {
            name: el.tags?.name || `${normCategory} Terdekat`,
            hasName: Boolean(el.tags?.name),
            lat: elLat,
            lng: elLng,
            distanceMeters: Math.round(haversineMeters(lat, lng, elLat, elLng)),
          };
        })
        .filter(Boolean)
        .sort((a, b) => {
          if (a.hasName !== b.hasName) return a.hasName ? -1 : 1;
          return a.distanceMeters - b.distanceMeters;
        });

      if (candidates.length > 0) {
        return candidates[0];
      }
    }
  } catch (err) {
    console.error("Overpass error, mencoba fallback Nominatim:", err.message);
  }

  // Lapis 2: Fallback ke Nominatim Search API (POI nyata, jarang timeout)
  const nominatimResult = await queryNominatimNearest(normCategory, lat, lng);
  if (nominatimResult) {
    return nominatimResult;
  }

  // Lapis 3: Darurat offline
  return {
    name: `${normCategory} Terdekat (Rekomendasi)`,
    lat: lat + 0.004,
    lng: lng + 0.004,
    distanceMeters: 600,
  };
}

app.get("/", (req, res) => {
  res.json({ status: "KoncoDalan AI Co-Pilot Backend aktif" });
});

async function handleVoiceDispatch(req, res) {
  const { prompt, lat, lng, convoy_context = "" } = req.body;
  if (!prompt) {
    return res.status(400).json({ error: "Field prompt wajib diisi" });
  }

  try {
    const systemPrompt =
      "Kamu adalah AI Co-Pilot untuk aplikasi konvoi motor/mobil bernama KoncoDalan.\n" +
      "Klasifikasikan pesan pengendara ke dalam JSON dengan format tepat:\n" +
      '{"action_type": "SUGGEST_TRANSIT" | "ALERT_GROUP" | "NONE", "category": "SPBU" | "MASJID" | "REST_AREA" | "BENGKEL" | "", "reply_text": "string"}\n' +
      "Aturan:\n" +
      "- Jika pengendara minta cari bensin/SPBU, masjid/sholat, makan/istirahat/rest area, atau bengkel/ban bocor, set action_type = SUGGEST_TRANSIT dan isi category yang sesuai.\n" +
      "- Jika pengendara melaporkan bahaya (macet, lubang, hujan, kecelakaan), set action_type = ALERT_GROUP.\n" +
      "- Jika pengendara menanyakan kondisi rombongan, siapa paling belakang, jarak tersisa, atau estimasi waktu tiba, jawab langsung menggunakan data KONTEKS ROMBONGAN di bawah dan set action_type = NONE.\n" +
      "- HANYA gunakan nama, jarak, dan status yang tertulis di KONTEKS ROMBONGAN. Dilarang mengarang nama atau jarak anggota; jika tidak ada data anggota lain, katakan jujur bahwa belum ada data anggota lain.\n" +
      "- reply_text wajib dalam bahasa Indonesia singkat (maksimal 2 kalimat), santai, jelas untuk dibacakan TTS.";

    const contextBlock = convoy_context
      ? `\nKONTEKS ROMBONGAN SAAT INI:\n${convoy_context}\n`
      : "";

    const response = await ai.models.generateContent({
      model: GEMINI_MODEL,
      contents: `${systemPrompt}${contextBlock}\nPesan pengendara: "${prompt}"`,
      config: { responseMimeType: "application/json" },
    });

    let parsed = {};
    try {
      parsed = JSON.parse(response.text || "{}");
    } catch {
      parsed = { action_type: "NONE", category: "", reply_text: response.text };
    }

    const actionType = parsed.action_type || "NONE";
    const category = (parsed.category || "").toUpperCase();
    const replyText = (parsed.reply_text || "Siap, tetap fokus di jalan.").trim();

    if (actionType === "SUGGEST_TRANSIT" && isValidCoord(lat, lng)) {
      const targetCategory = CATEGORY_OSM_TAG[category] ? category : "SPBU";
      const poi = await queryOverpassNearest(targetCategory, lat, lng);
      return res.json({
        reply_text: `Rekomendasi ${targetCategory} terdekat: ${poi.name} sekitar ${poi.distanceMeters} meter. Menunggu persetujuan Host.`,
        action_type: "SUGGEST_TRANSIT",
        suggested_name: poi.name,
        suggested_lat: poi.lat,
        suggested_lng: poi.lng,
        category: targetCategory,
      });
    }

    res.json({
      reply_text: replyText,
      action_type: actionType,
      suggested_name: "",
      suggested_lat: 0.0,
      suggested_lng: 0.0,
      category,
    });
  } catch (err) {
    console.error("Gemini error:", err.message);
    res.status(500).json({
      reply_text: "Maaf, AI Co-Pilot sedang mengalami gangguan koneksi.",
      action_type: "NONE",
      suggested_name: "",
      suggested_lat: 0.0,
      suggested_lng: 0.0,
      category: "",
    });
  }
}

async function handleFindTransit(req, res) {
  const { category = "SPBU", lat, lng, vehicle_type = "MOTOR" } = req.body;
  if (!isValidCoord(lat, lng)) {
    return res.status(400).json({ error: "Koordinat lat dan lng tidak valid" });
  }

  const result = await queryOverpassNearest(category, lat, lng);
  const vehicleNote =
    vehicle_type === "MOBIL" ? " (cocok untuk rombongan mobil)" : "";

  res.json({
    reply_text: `Rekomendasi ${category} terdekat adalah ${result.name} sekitar ${result.distanceMeters} meter${vehicleNote}. Menunggu persetujuan Host.`,
    action_type: "SUGGEST_TRANSIT",
    suggested_name: result.name,
    suggested_lat: result.lat,
    suggested_lng: result.lng,
    category,
  });
}

// Endpoint aktif di Android + alias sesuai spesifikasi KoncoDalan.md
app.post("/ask-copilot", handleVoiceDispatch);
app.post("/api/voice-dispatch", handleVoiceDispatch);
app.post("/find-transit", handleFindTransit);
app.post("/api/transit/recommend", handleFindTransit);

app.listen(PORT, "0.0.0.0", () => {
  console.log(`KoncoDalan Backend berjalan di http://0.0.0.0:${PORT}`);
});
