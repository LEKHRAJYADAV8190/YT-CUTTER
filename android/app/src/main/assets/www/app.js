const $ = (sel) => document.querySelector(sel);

const urlInput = $("#urlInput");
const loadBtn = $("#loadBtn");
const videoSection = $("#videoSection");
const clipSection = $("#clipSection");
const thumbnail = $("#thumbnail");
const videoTitle = $("#videoTitle");
const videoDuration = $("#videoDuration");
const player = $("#player");
const segmentsList = $("#segmentsList");
const addSegmentBtn = $("#addSegmentBtn");
const transitionSelect = $("#transitionSelect");
const qualityOptions = $("#qualityOptions");
const segmentCountLabel = $("#segmentCountLabel");
const totalDurationLabel = $("#totalDurationLabel");
const downloadBtn = $("#downloadBtn");
const statusMsg = $("#statusMsg");
const serverUrl = $("#serverUrl");

let videoData = null;
let totalSeconds = 0;
let currentUrl = "";
let segments = [];
let nextSegmentId = 1;
let selectedQuality = 720;
const MAX_SEGMENTS = 8;
const QUALITY_HINTS = {
  360: "360p — chhota size, mobile ke liye",
  480: "480p — balanced size",
  720: "720p recommended — fast aur clear",
  1080: "1080p — YouTube jaisi original quality (jab available ho)",
};

function isStandaloneAndroid() {
  return window.YTCutter && typeof YTCutter.getVideoInfo === "function";
}

function isWebWithServer() {
  return !isStandaloneAndroid();
}

function getApiBase() {
  return window.location.origin;
}

function updateServerLabel() {
  if (!serverUrl) return;
  if (isStandaloneAndroid()) {
    serverUrl.textContent = "Multiple clips combine — sirf phone me";
    return;
  }
  serverUrl.textContent = getApiBase();
}

updateServerLabel();

function initQualitySelector() {
  if (!qualityOptions) return;
  qualityOptions.querySelectorAll(".quality-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      qualityOptions.querySelectorAll(".quality-chip").forEach((c) => c.classList.remove("active"));
      chip.classList.add("active");
      selectedQuality = parseInt(chip.dataset.quality, 10) || 720;
      const hint = document.querySelector(".quality-hint");
      if (hint) hint.textContent = QUALITY_HINTS[selectedQuality] || "";
    });
  });
}

initQualitySelector();

function formatTime(seconds) {
  seconds = Math.max(0, Math.floor(seconds));
  const h = Math.floor(seconds / 3600);
  const m = Math.floor((seconds % 3600) / 60);
  const s = seconds % 60;
  if (h > 0) {
    return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  }
  return `${m}:${String(s).padStart(2, "0")}`;
}

function parseTimeInput(value) {
  value = value.trim();
  if (!value) return null;

  if (/^\d+(\.\d+)?$/.test(value)) {
    return parseFloat(value);
  }

  const parts = value.split(":").map(Number);
  if (parts.some(isNaN)) return null;

  if (parts.length === 2) {
    return parts[0] * 60 + parts[1];
  }
  if (parts.length === 3) {
    return parts[0] * 3600 + parts[1] * 60 + parts[2];
  }
  return null;
}

function timeDigitLimit() {
  return totalSeconds >= 3600 ? 6 : 4;
}

function digitsToSeconds(digits, limit) {
  const padded = digits.padStart(limit, "0");
  const n = parseInt(padded, 10) || 0;
  if (limit === 6) {
    let h = Math.floor(n / 10000);
    let m = Math.floor((n % 10000) / 100);
    let s = n % 100;
    if (s > 59) {
      m += Math.floor(s / 60);
      s %= 60;
    }
    if (m > 59) {
      h += Math.floor(m / 60);
      m %= 60;
    }
    return h * 3600 + m * 60 + s;
  }
  let m = Math.floor(n / 100);
  let s = n % 100;
  if (s > 59) {
    m += Math.floor(s / 60);
    s %= 60;
  }
  return m * 60 + s;
}

function secondsToDigits(seconds, limit) {
  seconds = Math.max(0, Math.floor(seconds));
  if (limit === 6) {
    const h = Math.floor(seconds / 3600);
    const m = Math.floor((seconds % 3600) / 60);
    const s = seconds % 60;
    return String(h * 10000 + m * 100 + s).padStart(6, "0");
  }
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return String(m * 100 + s).padStart(4, "0");
}

function bindShiftTimeInput(input, isStart, seg, syncFromSliders) {
  let buffer = "";

  input.setAttribute("inputmode", "numeric");
  input.setAttribute("autocomplete", "off");
  input.title = "Digit dabao — 1,2,3... left shift hote jayenge (jaise 1→0:01, 2→0:12)";

  input.addEventListener("focus", () => {
    const val = isStart ? seg.start : seg.end;
    buffer = secondsToDigits(val, timeDigitLimit()).replace(/^0+/, "") || "";
    setTimeout(() => input.select(), 0);
  });

  input.addEventListener("keydown", (e) => {
    if (/^\d$/.test(e.key)) {
      e.preventDefault();
      const limit = timeDigitLimit();
      buffer = (buffer + e.key).slice(-limit);
      let secs = clampTimeSeconds(digitsToSeconds(buffer, limit));
      if (isStart) {
        seg.start = Math.min(secs, Math.max(0, seg.end - 1));
      } else {
        seg.end = Math.max(secs, Math.min(totalSeconds, seg.start + 1));
      }
      syncFromSliders();
      return;
    }
    if (e.key === "Backspace") {
      e.preventDefault();
      buffer = buffer.slice(0, -1);
      let secs = buffer ? clampTimeSeconds(digitsToSeconds(buffer, timeDigitLimit())) : 0;
      if (isStart) {
        seg.start = Math.min(secs, Math.max(0, seg.end - 1));
      } else {
        seg.end = Math.max(secs, Math.min(totalSeconds, seg.start + 1));
      }
      syncFromSliders();
      return;
    }
    if (e.key === "Enter") {
      e.preventDefault();
      input.blur();
    }
  });

  input.addEventListener("paste", (e) => {
    e.preventDefault();
    const parsed = parseTimeInput(e.clipboardData.getData("text"));
    if (parsed === null) return;
    const secs = clampTimeSeconds(parsed);
    if (isStart) {
      seg.start = Math.min(secs, Math.max(0, seg.end - 1));
    } else {
      seg.end = Math.max(secs, Math.min(totalSeconds, seg.start + 1));
    }
    buffer = secondsToDigits(isStart ? seg.start : seg.end, timeDigitLimit()).replace(/^0+/, "") || "";
    syncFromSliders();
  });

  input.addEventListener("blur", () => {
    const val = isStart ? seg.start : seg.end;
    buffer = secondsToDigits(val, timeDigitLimit()).replace(/^0+/, "") || "";
  });
}

function clampTimeSeconds(secs) {
  return Math.min(Math.max(0, Math.floor(secs)), totalSeconds);
}

function setStatus(msg, type = "info") {
  statusMsg.textContent = msg;
  statusMsg.className = `status-msg ${type}`;
}

function createSegment(startSec, endSec) {
  return {
    id: nextSegmentId++,
    start: Math.max(0, Math.floor(startSec)),
    end: Math.min(totalSeconds, Math.floor(endSec)),
  };
}

function initSegments() {
  if (totalSeconds < 120) {
    segments = [createSegment(0, Math.min(60, totalSeconds))];
  } else {
    const opt1End = Math.min(120, totalSeconds);
    const opt2Start = Math.min(420, Math.max(opt1End + 30, totalSeconds - 120));
    const opt2End = Math.min(opt2Start + 60, totalSeconds);
    segments = [createSegment(0, opt1End)];
    if (opt2End > opt2Start) {
      segments.push(createSegment(opt2Start, opt2End));
    }
  }
  renderSegments();
}

function renderSegments() {
  segmentsList.innerHTML = "";

  segments.forEach((seg, index) => {
    const card = document.createElement("div");
    card.className = "segment-card";
    card.dataset.id = seg.id;

    const clipLen = Math.max(0, seg.end - seg.start);
    const leftPct = totalSeconds ? (seg.start / totalSeconds) * 100 : 0;
    const widthPct = totalSeconds ? (clipLen / totalSeconds) * 100 : 0;

    card.innerHTML = `
      <div class="segment-header">
        <span class="segment-badge">Option ${index + 1}</span>
        <span class="segment-duration">${formatTime(clipLen)}</span>
        <button type="button" class="btn-remove" ${segments.length <= 1 ? "disabled" : ""} aria-label="Remove">✕</button>
      </div>
      <div class="time-grid">
        <div class="time-field">
          <label class="label">Start</label>
          <input type="text" class="seg-start time-shift-input" value="${formatTime(seg.start)}" inputmode="numeric" autocomplete="off" placeholder="0:00">
        </div>
        <div class="time-field">
          <label class="label">End</label>
          <input type="text" class="seg-end time-shift-input" value="${formatTime(seg.end)}" inputmode="numeric" autocomplete="off" placeholder="0:00">
        </div>
      </div>
      <p class="hint time-entry-hint">Time: digit dabao — 1→0:01, phir 2→0:12, 3→1:23 (left shift)</p>
      <div class="segment-sliders">
        <div class="range-labels">
          <span class="seg-start-label">${formatTime(seg.start)}</span>
          <span class="seg-len-label">${formatTime(clipLen)}</span>
          <span class="seg-end-label">${formatTime(seg.end)}</span>
        </div>
        <div class="dual-range">
          <input type="range" class="seg-start-range" min="0" max="${totalSeconds}" value="${seg.start}" step="1">
          <input type="range" class="seg-end-range" min="0" max="${totalSeconds}" value="${seg.end}" step="1">
          <div class="range-track">
            <div class="range-fill" style="left:${leftPct}%;width:${widthPct}%"></div>
          </div>
        </div>
      </div>
      <div class="presets">
        <span class="presets-label">Quick:</span>
        <button type="button" class="chip seg-chip" data-seconds="30">30s</button>
        <button type="button" class="chip seg-chip" data-seconds="60">1m</button>
        <button type="button" class="chip seg-chip" data-seconds="120">2m</button>
        <button type="button" class="chip seg-chip" data-seconds="300">5m</button>
      </div>
    `;

    bindSegmentEvents(card, seg);
    segmentsList.appendChild(card);
  });

  updateSummary();
}

function bindSegmentEvents(card, seg) {
  const startInput = card.querySelector(".seg-start");
  const endInput = card.querySelector(".seg-end");
  const startRange = card.querySelector(".seg-start-range");
  const endRange = card.querySelector(".seg-end-range");
  const rangeFill = card.querySelector(".range-fill");
  const startLabel = card.querySelector(".seg-start-label");
  const endLabel = card.querySelector(".seg-end-label");
  const lenLabel = card.querySelector(".seg-len-label");
  const durationLabel = card.querySelector(".segment-duration");

  function syncFromSliders() {
    let start = parseInt(startRange.value, 10);
    let end = parseInt(endRange.value, 10);

    if (start >= end) {
      end = Math.min(start + 1, totalSeconds);
      endRange.value = end;
    }

    seg.start = start;
    seg.end = end;
    const len = end - start;

    startInput.value = formatTime(start);
    endInput.value = formatTime(end);
    startLabel.textContent = formatTime(start);
    endLabel.textContent = formatTime(end);
    lenLabel.textContent = formatTime(len);
    durationLabel.textContent = formatTime(len);

    const leftPct = (start / totalSeconds) * 100;
    const widthPct = (len / totalSeconds) * 100;
    rangeFill.style.left = `${leftPct}%`;
    rangeFill.style.width = `${widthPct}%`;

    updateSummary();
  }

  function syncFromDigitInput() {
    startRange.value = seg.start;
    endRange.value = seg.end;
    syncFromSliders();
  }

  bindShiftTimeInput(startInput, true, seg, syncFromDigitInput);
  bindShiftTimeInput(endInput, false, seg, syncFromDigitInput);

  startRange.addEventListener("input", syncFromSliders);
  endRange.addEventListener("input", syncFromSliders);

  card.querySelector(".btn-remove").addEventListener("click", () => {
    if (segments.length <= 1) return;
    segments = segments.filter((s) => s.id !== seg.id);
    renderSegments();
  });

  card.querySelectorAll(".seg-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      const secs = parseInt(chip.dataset.seconds, 10);
      const newEnd = Math.min(seg.start + secs, totalSeconds);
      endRange.value = newEnd;
      syncFromSliders();
    });
  });
}

function updateSummary() {
  const total = segments.reduce((sum, s) => sum + Math.max(0, s.end - s.start), 0);
  segmentCountLabel.textContent = `${segments.length} clip${segments.length > 1 ? "s" : ""}`;
  totalDurationLabel.textContent = `Total: ${formatTime(total)}`;
}

function addSegment() {
  if (segments.length >= MAX_SEGMENTS) {
    setStatus(`Maximum ${MAX_SEGMENTS} options add kar sakte ho`, "error");
    return;
  }

  const lastEnd = segments.length ? segments[segments.length - 1].end : 0;
  const start = Math.min(lastEnd + 30, totalSeconds - 60);
  const end = Math.min(start + 60, totalSeconds);
  segments.push(createSegment(Math.max(0, start), Math.max(start + 1, end)));
  renderSegments();
}

function getSegmentsPayload() {
  return segments.map((s) => ({
    start: formatTime(s.start),
    end: formatTime(s.end),
  }));
}

function validateSegments() {
  for (let i = 0; i < segments.length; i++) {
    const s = segments[i];
    if (s.end <= s.start) {
      throw new Error(`Option ${i + 1}: end time start ke baad hona chahiye`);
    }
    if (s.end - s.start > 600) {
      throw new Error(`Option ${i + 1}: maximum 10 minute ki clip`);
    }
  }
  const total = segments.reduce((sum, s) => sum + (s.end - s.start), 0);
  if (total > 1800) {
    throw new Error("Total sab clips mila ke 30 minute se zyada nahi ho sakti");
  }
}

function applyVideoData(data) {
  videoData = data;
  videoTitle.textContent = data.title;
  videoDuration.textContent = `Duration: ${data.duration_text}`;
  if (data.thumbnail) {
    thumbnail.src = data.thumbnail;
    thumbnail.hidden = false;
  }

  const playerWrap = document.querySelector(".player-wrap");
  if (isStandaloneAndroid()) {
    if (playerWrap) playerWrap.style.display = "none";
    thumbnail.classList.add("thumbnail-large");
    thumbnail.style.cursor = "pointer";
    thumbnail.title = "YouTube pe kholo";
    thumbnail.onclick = () => {
      if (data.video_id && YTCutter.openYouTube) {
        YTCutter.openYouTube(data.video_id);
      }
    };
  } else if (data.video_id) {
    if (playerWrap) playerWrap.style.display = "";
    player.src = `https://www.youtube.com/embed/${data.video_id}?rel=0`;
  }

  totalSeconds = Math.floor(data.duration || 300);
  videoSection.classList.remove("hidden");
  clipSection.classList.remove("hidden");
  initSegments();
  setStatus("Options set karo aur Combine & Download dabao", "success");
}

async function apiFetch(path, options) {
  return fetch(`${getApiBase()}${path}`, options);
}

async function loadVideo() {
  const url = urlInput.value.trim();
  if (!url) {
    setStatus("Pehle YouTube link paste karo", "error");
    return;
  }

  loadBtn.disabled = true;
  loadBtn.textContent = "...";
  setStatus("Video info load ho rahi hai...", "info");
  currentUrl = url;

  if (isStandaloneAndroid()) {
    YTCutter.getVideoInfo(url);
    return;
  }

  try {
    const res = await apiFetch("/api/info", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ url }),
    });

    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "Video load nahi hui");

    applyVideoData(data);
  } catch (err) {
    setStatus(err.message, "error");
  } finally {
    loadBtn.disabled = false;
    loadBtn.textContent = "Load";
  }
}

window.onNativeVideoInfo = function (payload) {
  loadBtn.disabled = false;
  loadBtn.textContent = "Load";
  if (!payload.success) {
    setStatus(payload.message || "Video load nahi hui", "error");
    return;
  }
  try {
    applyVideoData(payload.data);
  } catch (_err) {
    setStatus("Video info parse nahi hui", "error");
  }
};

function resetDownloadButton() {
  downloadBtn.disabled = false;
  downloadBtn.querySelector(".btn-text").classList.remove("hidden");
  downloadBtn.querySelector(".btn-loader").classList.add("hidden");
}

window.onNativeDownloadDone = function (payload) {
  resetDownloadButton();
  setStatus(payload.message, payload.success ? "success" : "error");
};

window.onNativeProgress = function (pct, msg) {
  setStatus(msg || `Download ho rahi hai... ${pct}%`, "info");
};

async function saveBlobDownload(blob, filename) {
  const blobUrl = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = blobUrl;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(blobUrl);
}

async function downloadClip() {
  if (!currentUrl || !videoData) return;

  try {
    validateSegments();
  } catch (err) {
    setStatus(err.message, "error");
    return;
  }

  const payload = {
    url: currentUrl,
    segments: getSegmentsPayload(),
    quality: selectedQuality,
    transition: transitionSelect.value,
    transition_duration: 0.6,
  };

  downloadBtn.disabled = true;
  downloadBtn.querySelector(".btn-text").classList.add("hidden");
  downloadBtn.querySelector(".btn-loader").classList.remove("hidden");
  setStatus(
    segments.length > 1
      ? `${segments.length} clips download + combine ho rahi hain...`
      : "Clip download ho rahi hai...",
    "info"
  );

  if (isStandaloneAndroid()) {
    YTCutter.downloadClip(JSON.stringify(payload));
    return;
  }

  try {
    const res = await apiFetch("/api/download", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });

    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.detail || "Download fail ho gaya");
    }

    const blob = await res.blob();
    const disposition = res.headers.get("Content-Disposition") || "";
    const match = disposition.match(/filename="?([^";\n]+)"?/);
    const filename = match ? match[1] : "youtube-clip.mp4";

    await saveBlobDownload(blob, filename);
    setStatus("Download ho gaya! Gallery/Files me check karo", "success");
  } catch (err) {
    setStatus(err.message, "error");
  } finally {
    resetDownloadButton();
  }
}

loadBtn.addEventListener("click", loadVideo);
urlInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter") loadVideo();
});

addSegmentBtn.addEventListener("click", addSegment);
downloadBtn.addEventListener("click", downloadClip);

if ("serviceWorker" in navigator && isWebWithServer()) {
  navigator.serviceWorker.register("/sw.js").catch(() => {});
}
