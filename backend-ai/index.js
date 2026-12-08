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

function formatDist(meters) {
  if (meters >= 1000) {
    return `${(meters / 1000).toFixed(1)} kilometer`;
  }
  return `${meters} meter`;
}

function isSpecificName(name, normCategory) {
  if (!name) return false;
  const clean = name.trim().toLowerCase();
  const generic = new Set(["masjid", "mushola", "spbu", "pom bensin", "restoran", "bengkel", "fuel", "mosque", normCategory.toLowerCase()]);
  return clean.length > 3 && !generic.has(clean) && !clean.includes("terdekat");
}

async function queryNominatimNearest(normCategory, lat, lng) {
  const keyword = CATEGORY_NOMINATIM_QUERY[normCategory] || "SPBU";
  const delta = 0.035; // ~3.8 km bounding box
  const viewbox = `${lng - delta},${lat + delta},${lng + delta},${lat - delta}`;
  const url =
    `https://nominatim.openstreetmap.org/search?q=${encodeURIComponent(keyword)}` +
    `&format=json&limit=20&bounded=1&viewbox=${encodeURIComponent(viewbox)}`;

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
            hasSpecificName: isSpecificName(shortName, normCategory),
            lat: elLat,
            lng: elLng,
            distanceMeters: Math.round(haversineMeters(lat, lng, elLat, elLng)),
          };
        })
        .filter(Boolean)
        .sort((a, b) => {
          if (Math.abs(a.distanceMeters - b.distanceMeters) < 500 && a.hasSpecificName !== b.hasSpecificName) {
            return a.hasSpecificName ? -1 : 1;
          }
          return a.distanceMeters - b.distanceMeters;
        });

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
      node${tag}(around:3000,${lat},${lng});
      way${tag}(around:3000,${lat},${lng});
    );
    out center 50;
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
            hasSpecificName: isSpecificName(el.tags?.name, normCategory),
            lat: elLat,
            lng: elLng,
            distanceMeters: Math.round(haversineMeters(lat, lng, elLat, elLng)),
          };
        })
        .filter(Boolean)
        .sort((a, b) => {
          // Utamakan jarak paling dekat; nama spesifik menang jika selisih jarak < 400 m
          if (Math.abs(a.distanceMeters - b.distanceMeters) < 400 && a.hasSpecificName !== b.hasSpecificName) {
            return a.hasSpecificName ? -1 : 1;
          }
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

async function callGeminiWithRetry(contents) {
  let lastErr = null;
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      return await ai.models.generateContent({
        model: GEMINI_MODEL,
        contents,
        config: {
          responseMimeType: "application/json",
          thinkingConfig: { thinkingBudget: 0 },
        },
      });
    } catch (err) {
      lastErr = err;
      const msg = String(err?.message || "");
      const isTransient = msg.includes("503") || msg.includes("UNAVAILABLE") || msg.includes("429");
      if (!isTransient || attempt === 1) throw err;
      await new Promise((r) => setTimeout(r, 700));
    }
  }
  throw lastErr;
}

function detectLocalFallbackIntent(prompt) {
  const lower = String(prompt || "").toLowerCase();
  if (/spbu|bensin|pertamina|bbm|pertalite|pertamax/.test(lower)) {
    return { action_type: "SUGGEST_TRANSIT", category: "SPBU" };
  }
  if (/masjid|mushola|sholat|shalat|ibadah/.test(lower)) {
    return { action_type: "SUGGEST_TRANSIT", category: "MASJID" };
  }
  if (/rest area|makan|warung|kafe|kopi|istirahat|lapar/.test(lower)) {
    return { action_type: "SUGGEST_TRANSIT", category: "REST_AREA" };
  }
  if (/bengkel|tambal ban|bocor|mogok|oli/.test(lower)) {
    return { action_type: "SUGGEST_TRANSIT", category: "BENGKEL" };
  }
  if (/lubang|berlubang|jalan rusak/.test(lower)) {
    return { action_type: "ALERT_GROUP", category: "LUBANG", reply_text: "Siap, laporan jalan berlubang diteruskan ke seluruh rombongan." };
  }
  if (/macet|padat|antre/.test(lower)) {
    return { action_type: "ALERT_GROUP", category: "MACET", reply_text: "Siap, laporan kemacetan diteruskan ke seluruh rombongan." };
  }
  if (/hujan|deras|licin/.test(lower)) {
    return { action_type: "ALERT_GROUP", category: "HUJAN", reply_text: "Siap, laporan hujan diteruskan. Kurangi kecepatan dan jaga jarak aman." };
  }
  return null;
}

async function handleVoiceDispatch(req, res) {
  const { prompt, lat, lng, convoy_context = "" } = req.body;
  if (!prompt) {
    return res.status(400).json({ error: "Field prompt wajib diisi" });
  }

  try {
    const systemPrompt =
      "Kamu adalah AI Co-Pilot cerdas & ramah untuk aplikasi konvoi motor/mobil bernama KoncoDalan.\n" +
      "Fitur aplikasi KoncoDalan yang bisa kamu jelaskan jika ditanya: Peta real-time rombongan, Smart Status Pill & daftar pengendara, Role Sweeper (penjaga belakang), Request Singgah/Transit multi-waypoint (SPBU, Masjid, Rest Area, Bengkel), Lapor Jalan (Macet/Lubang/Hujan), Deteksi Benturan & SOS otomatis, Auto Dark Mode (sensor cahaya), Kompas arah panah, Tahan Bicara (PTT/TTS), dan Riwayat Perjalanan.\n\n" +
      "Klasifikasikan pesan pengendara ke dalam JSON dengan format tepat:\n" +
      '{"action_type": "SUGGEST_TRANSIT" | "ALERT_GROUP" | "NONE", "category": "SPBU" | "MASJID" | "REST_AREA" | "BENGKEL" | "MACET" | "LUBANG" | "HUJAN" | "", "reply_text": "string"}\n\n' +
      "Aturan:\n" +
      "1. Jika pengendara menanyakan ATAU minta cari bensin/SPBU, masjid/mushola/sholat, makan/istirahat/rest area, atau bengkel/ban bocor (contoh: 'masjid terdekat apa?', 'SPBU di mana?', 'cari warung') -> SELALU set action_type = SUGGEST_TRANSIT dan category = SPBU / MASJID / REST_AREA / BENGKEL.\n" +
      "2. Jika pengendara melaporkan hambatan jalan (macet, jalan berlubang, hujan deras, kecelakaan) -> set action_type = ALERT_GROUP dan category = MACET / LUBANG / HUJAN.\n" +
      "3. Jika pengendara menanyakan posisi/jarak/status anggota rombongan saat ini -> jawab HANYA berdasarkan fakta di KONTEKS ROMBONGAN (jangan mengarang nama/jarak anggota). Jika belum ada anggota lain, katakan jujur.\n" +
      "4. Jika pengendara bertanya hal umum (tips berkendara, otomotif, wisata, kuliner, jarak antar kota, pengetahuan umum) ATAU bertanya tentang fitur/cara pakai KoncoDalan -> JAWAB DENGAN CERDAS, membantu, dan bebas gunakan pengetahuan umummu! Set action_type = NONE.\n" +
      "5. reply_text wajib dalam bahasa Indonesia yang natural, santai, maksimal 2-3 kalimat, jelas untuk dibacakan lewat suara (TTS).";

    const contextBlock = convoy_context
      ? `\nKONTEKS ROMBONGAN SAAT INI:\n${convoy_context}\n`
      : "";

    const response = await callGeminiWithRetry(`${systemPrompt}${contextBlock}\nPesan pengendara: "${prompt}"`);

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
      const labelCat = CATEGORY_NOMINATIM_QUERY[targetCategory] || targetCategory;
      return res.json({
        reply_text: `${labelCat} terdekat adalah ${poi.name}, jaraknya sekitar ${formatDist(poi.distanceMeters)} dari posisimu.`,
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
    console.error("Gemini error (pakai fallback jika intent terdeteksi):", err.message);
    const localIntent = detectLocalFallbackIntent(prompt);
    if (localIntent?.action_type === "SUGGEST_TRANSIT" && isValidCoord(lat, lng)) {
      const poi = await queryOverpassNearest(localIntent.category, lat, lng);
      const labelCat = CATEGORY_NOMINATIM_QUERY[localIntent.category] || localIntent.category;
      return res.json({
        reply_text: `${labelCat} terdekat adalah ${poi.name}, jaraknya sekitar ${formatDist(poi.distanceMeters)} dari posisimu.`,
        action_type: "SUGGEST_TRANSIT",
        suggested_name: poi.name,
        suggested_lat: poi.lat,
        suggested_lng: poi.lng,
        category: localIntent.category,
      });
    }
    if (localIntent?.action_type === "ALERT_GROUP") {
      return res.json({
        reply_text: localIntent.reply_text,
        action_type: "ALERT_GROUP",
        suggested_name: "",
        suggested_lat: 0.0,
        suggested_lng: 0.0,
        category: localIntent.category,
      });
    }
    res.status(503).json({
      reply_text: "Server AI Gemini sedang padat, silakan coba beberapa detik lagi.",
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
  const labelCat = CATEGORY_NOMINATIM_QUERY[category.toUpperCase()] || category;
  const vehicleNote =
    vehicle_type === "MOBIL" ? " (cocok untuk rombongan mobil)" : "";

  res.json({
    reply_text: `${labelCat} terdekat adalah ${result.name}, jaraknya sekitar ${formatDist(result.distanceMeters)}${vehicleNote}.`,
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
