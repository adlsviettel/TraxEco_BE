import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import net from 'node:net';
import os from 'node:os';
import { spawn, exec } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ROOT_DIR = path.resolve(__dirname, '..');
const DIST_DIR = path.join(ROOT_DIR, 'dist-services');
const RUNTIME_DIR = path.join(DIST_DIR, 'runtime');
const LOGS_DIR = path.join(ROOT_DIR, 'logs');
const MAVEN_CMD = path.join(ROOT_DIR, 'apache-maven-3.9.6', 'bin', 'mvn.cmd');
const MONITOR_PORT = Number(process.env.MONITOR_PORT || 8099);

// Auto-detect JDK 21
const JDK21_Candidates = [
  'C:\\Program Files\\Java\\jdk-21',
  path.join(os.homedir(), '.jdks', 'openjdk-21.0.1')
];
let JAVA_HOME = process.env.JAVA_HOME || '';
let JAVA_EXE = 'java';
for (const cand of JDK21_Candidates) {
  if (fs.existsSync(path.join(cand, 'bin', 'java.exe'))) {
    JAVA_HOME = cand;
    JAVA_EXE = path.join(cand, 'bin', 'java.exe');
    break;
  }
}

if (!fs.existsSync(DIST_DIR)) fs.mkdirSync(DIST_DIR, { recursive: true });
if (!fs.existsSync(RUNTIME_DIR)) fs.mkdirSync(RUNTIME_DIR, { recursive: true });
if (!fs.existsSync(LOGS_DIR)) fs.mkdirSync(LOGS_DIR, { recursive: true });

const REGISTRY_PATH = path.join(ROOT_DIR, 'services-registry.json');
const DEPLOY_PKG_REGISTRY_PATH = path.join(ROOT_DIR, 'Server-Deploy-Package', 'services-registry.json');
const TELEGRAM_CONFIG_PATH = path.join(ROOT_DIR, 'telegram-config.json');
const DEPLOY_PKG_TELEGRAM_PATH = path.join(ROOT_DIR, 'Server-Deploy-Package', 'telegram-config.json');

let telegramConfig = {
  enabled: true,
  botToken: '9112370530:AAFkw4F42I-gcHzQKlO6g8FZHMq0IvN5qAw',
  chatId: '6432191273',
  proxyUrl: 'https://script.google.com/macros/s/AKfycbzcSyUQuxwxh6Vl50agelBhkwBXWC7DbIJrlxgsY0KMdeR9U6QGPdOINlI7l6usCMRHsQ/exec',
  notifyOnDown: true,
  notifyOnRecover: true
};

function loadTelegramConfig() {
  try {
    if (fs.existsSync(TELEGRAM_CONFIG_PATH)) {
      const parsed = JSON.parse(fs.readFileSync(TELEGRAM_CONFIG_PATH, 'utf8'));
      telegramConfig = { ...telegramConfig, ...parsed };
    }
  } catch {}
}

function saveTelegramConfig(cfg) {
  telegramConfig = { ...telegramConfig, ...cfg };
  const json = JSON.stringify(telegramConfig, null, 2);
  fs.writeFileSync(TELEGRAM_CONFIG_PATH, json, 'utf8');
  try {
    if (fs.existsSync(path.dirname(DEPLOY_PKG_TELEGRAM_PATH))) {
      fs.writeFileSync(DEPLOY_PKG_TELEGRAM_PATH, json, 'utf8');
    }
  } catch {}
}

loadTelegramConfig();

const DEFAULT_MODULES = [
  {
    key: 'gateway',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-core-gateway',
    title: 'Core Gateway & Auth',
    shortName: 'GATEWAY',
    serviceName: 'TraxEco-Gateway',
    port: 8200,
    jarName: 'traxeco-core-gateway.jar',
    jarRelPath: 'dist-services/traxeco-core-gateway.jar',
    xmx: '512m',
    color: '#0284c7',
    routes: ['/api/auth/**', '/api/accounts/**', '/api/permissions/**', '/api/apps/**', '/ws-qc/**', 'Reverse Proxy -> 8201+']
  },
  {
    key: 'fgs',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-fgs-wh',
    title: 'FGS Smart Warehouse',
    shortName: 'FGS-WH',
    serviceName: 'TraxEco-FGS',
    port: 8201,
    jarName: 'traxeco-fgs-wh.jar',
    jarRelPath: 'dist-services/traxeco-fgs-wh.jar',
    xmx: '768m',
    color: '#2563eb',
    routes: ['/api/shipping', '/api/location', '/api/pack', '/api/packing-plan', '/api/pending-po', '/api/plan-load', '/api/inspection', '/api/scan-history', '/api/v2/label-config', '/api/total-tv']
  },
  {
    key: 'fabric',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-fabric-wh',
    title: 'Fabric Warehouse (Kho Vải)',
    shortName: 'FABRIC-WH',
    serviceName: 'TraxEco-FabricWH',
    port: 8202,
    jarName: 'traxeco-fabric-wh.jar',
    jarRelPath: 'dist-services/traxeco-fabric-wh.jar',
    xmx: '768m',
    color: '#16a34a',
    routes: ['/api/fabric-wh/**']
  },
  {
    key: 'qcfb',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-qcfb-wh',
    title: 'QCFB 4-Point Inspection',
    shortName: 'QCFB-WH',
    serviceName: 'TraxEco-QCFB',
    port: 8203,
    jarName: 'traxeco-qcfb-wh.jar',
    jarRelPath: 'dist-services/traxeco-qcfb-wh.jar',
    xmx: '512m',
    color: '#0d9488',
    routes: ['/api/qcfb/**', '/api/qc/**']
  },
  {
    key: 'clinic',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-clinic',
    title: 'Clinic Management (Y Tế)',
    shortName: 'CLINIC',
    serviceName: 'TraxEco-Clinic',
    port: 8204,
    jarName: 'traxeco-clinic.jar',
    jarRelPath: 'dist-services/traxeco-clinic.jar',
    xmx: '512m',
    color: '#e11d48',
    routes: ['/api/clinic/**']
  },
  {
    key: 'f2s',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-f2s-delivery',
    title: 'F2S Sewing Delivery',
    shortName: 'F2S-DELIVERY',
    serviceName: 'TraxEco-F2S',
    port: 8205,
    jarName: 'traxeco-f2s-delivery.jar',
    jarRelPath: 'dist-services/traxeco-f2s-delivery.jar',
    xmx: '512m',
    color: '#ea580c',
    routes: ['/api/f2s/**', '/api/f2s-delivery/**']
  },
  {
    key: 'tcc',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-tcc',
    title: 'TCC Template System',
    shortName: 'TCC',
    serviceName: 'TraxEco-TCC',
    port: 8206,
    jarName: 'traxeco-tcc.jar',
    jarRelPath: 'dist-services/traxeco-tcc.jar',
    xmx: '512m',
    color: '#7c3aed',
    routes: ['/api/tcc/**']
  },
  {
    key: 'it',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-it-inventory',
    title: 'IT Inventory (INSW / ERP)',
    shortName: 'IT-INVENTORY',
    serviceName: 'TraxEco-ITInventory',
    port: 8207,
    jarName: 'traxeco-it-inventory.jar',
    jarRelPath: 'dist-services/traxeco-it-inventory.jar',
    xmx: '512m',
    color: '#4f46e5',
    routes: ['/api/insw/**', '/api/files/**', '/api/master-data/**', '/api/logs/**', '/api/dashboard/**']
  },
  {
    key: 'rd',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-rd-material',
    title: 'RD Material Library & AI',
    shortName: 'RD-MATERIAL',
    serviceName: 'TraxEco-RDMaterial',
    port: 8208,
    jarName: 'traxeco-rd-material.jar',
    jarRelPath: 'dist-services/traxeco-rd-material.jar',
    xmx: '512m',
    color: '#9333ea',
    routes: ['/api/rd-items/**']
  },
  {
    key: 'coo',
    isBuiltIn: true,
    isLibrary: false,
    module: 'traxeco-coo-accessory',
    title: 'COO, QC-Acc & Accessory WH',
    shortName: 'COO-ACCESSORY',
    serviceName: 'TraxEco-COOAccessory',
    port: 8209,
    jarName: 'traxeco-coo-accessory.jar',
    jarRelPath: 'dist-services/traxeco-coo-accessory.jar',
    xmx: '512m',
    color: '#d97706',
    routes: ['/api/coo/**', '/api/qc-accessory/**', '/api/accessory-wh/**']
  }
];

function loadModulesRegistry() {
  try {
    if (fs.existsSync(REGISTRY_PATH)) {
      const parsed = JSON.parse(fs.readFileSync(REGISTRY_PATH, 'utf8'));
      if (Array.isArray(parsed) && parsed.length > 0) {
        return parsed.map((m) => ({
          ...m,
          isLibrary: false,
          jarRelPath: m.jarRelPath || `dist-services/${m.jarName}`
        }));
      }
    }
  } catch {}
  return [...DEFAULT_MODULES];
}

function saveModulesRegistry(mods) {
  const clean = mods.filter((m) => !m.isLibrary).map((m) => ({
    key: m.key,
    isBuiltIn: Boolean(m.isBuiltIn),
    module: m.module,
    title: m.title,
    shortName: m.shortName,
    serviceName: m.serviceName,
    port: Number(m.port),
    jarName: m.jarName,
    jarRelPath: `dist-services/${m.jarName}`,
    xmx: m.xmx || '512m',
    color: m.color || '#3b82f6',
    routes: Array.isArray(m.routes) ? m.routes : []
  }));
  const json = JSON.stringify(clean, null, 2);
  fs.writeFileSync(REGISTRY_PATH, json, 'utf8');
  try {
    if (fs.existsSync(path.dirname(DEPLOY_PKG_REGISTRY_PATH))) {
      fs.writeFileSync(DEPLOY_PKG_REGISTRY_PATH, json, 'utf8');
    }
  } catch {}
}

export let MODULES = loadModulesRegistry();

const activeOps = new Map();
const buildLogs = new Map();
const eventTimeline = [];

function addEvent(key, type, message) {
  const entry = {
    id: Date.now() + '-' + Math.random().toString(36).slice(2, 6),
    timestamp: new Date().toISOString(),
    key,
    type,
    message
  };
  eventTimeline.unshift(entry);
  if (eventTimeline.length > 80) eventTimeline.length = 80;
}

function appendBuildLog(key, line) {
  if (!buildLogs.has(key)) buildLogs.set(key, []);
  const arr = buildLogs.get(key);
  const ts = new Date().toLocaleTimeString('vi-VN', { hour12: false });
  for (const part of String(line).split(/\r?\n/)) {
    if (part.trim().length > 0) {
      arr.push(`[${ts}] ${part}`);
    }
  }
  if (arr.length > 600) arr.splice(0, arr.length - 600);
}

addEvent('system', 'info', `TraxEco Modular Service Monitor initialized on port ${MONITOR_PORT} (Gateway :8200, Services :8201-:8209)`);

function execPromise(cmd, opts = {}) {
  return new Promise((resolve) => {
    exec(cmd, { windowsHide: true, maxBuffer: 10 * 1024 * 1024, ...opts }, (err, stdout, stderr) => {
      resolve({ err, stdout: stdout || '', stderr: stderr || '' });
    });
  });
}

function checkTcpPort(port, timeoutMs = 250) {
  return new Promise((resolve) => {
    const start = performance.now();
    const socket = new net.Socket();
    let settled = false;
    const finish = (open) => {
      if (settled) return;
      settled = true;
      socket.destroy();
      resolve({ open, latencyMs: open ? Math.max(1, Math.round(performance.now() - start)) : null });
    };
    socket.setTimeout(timeoutMs);
    socket.once('connect', () => finish(true));
    socket.once('timeout', () => finish(false));
    socket.once('error', () => finish(false));
    socket.connect(port, '127.0.0.1');
  });
}

let latestSnapshot = {
  updatedAt: new Date().toISOString(),
  host: {
    hostname: os.hostname(),
    totalMemGb: +(os.totalmem() / 1073741824).toFixed(1),
    freeMemGb: +(os.freemem() / 1073741824).toFixed(1),
    cpus: os.cpus().length,
    javaHome: JAVA_HOME || 'System Default'
  },
  modules: [],
  events: eventTimeline
};

const pidStartTimes = new Map();
const prevServiceUpState = new Map();
const alertedDownSet = new Set();
let tgBotConnected = false;
let tgBotUsername = 'TraxEco_Bot';
let tgLastUpdateId = 0;
let isRefreshing = false;

function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

function stripHtmlTags(str) {
  return String(str || '')
    .replace(/<\/?(?:b|strong|i|em|u|s|code|pre|a)[^>]*>/gi, '')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&');
}

async function sendTelegramMessage(text, targetChatId = null, inlineKeyboard = null) {
  if (!telegramConfig.botToken) return false;
  const chatId = targetChatId || telegramConfig.chatId;
  if (!chatId) return false;
  const cleanText = stripHtmlTags(text);

  const payload = {
    chat_id: chatId,
    text: cleanText,
    disable_web_page_preview: true
  };
  if (inlineKeyboard) {
    payload.reply_markup = { inline_keyboard: inlineKeyboard };
  }

  // 1. Direct Telegram API
  try {
    const res = await fetch(`https://api.telegram.org/bot${telegramConfig.botToken}/sendMessage`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    });
    if (res.ok) return true;
  } catch {}

  // 2. Fallback Google Apps Script Proxy
  if (telegramConfig.proxyUrl) {
    try {
      const res = await fetch(telegramConfig.proxyUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          token: telegramConfig.botToken,
          bot_token: telegramConfig.botToken,
          chat_id: chatId,
          text: cleanText
        })
      });
      if (res.ok) return true;
    } catch {}
  }
  return false;
}

function checkServiceTransitionsForTelegram(moduleList) {
  if (!telegramConfig.enabled) return;
  const nowStr = new Date().toLocaleTimeString('vi-VN', { hour12: false });

  for (const m of moduleList) {
    if (m.isLibrary) continue;
    const prevUp = prevServiceUpState.get(m.key);
    prevServiceUpState.set(m.key, m.isUp);

    // Không bắn cảnh báo khi đang chủ động bấm Restart/Stop/Start trên UI hoặc Bot
    if (activeOps.has(m.key)) continue;

    if (prevUp === true && !m.isUp && telegramConfig.notifyOnDown) {
      alertedDownSet.add(m.key);
      addEvent(m.key, 'error', `⚠️ Service [${m.title}] (Port :${m.port}) vừa bị DOWN! Đã gửi cảnh báo Telegram.`);
      const msg =
        `🚨 <b>[TRAXECO MONITOR] CẢNH BÁO SERVICE BỊ DOWN!</b>\n` +
        `━━━━━━━━━━━━━━━━━━━━\n` +
        `• <b>Service:</b> ${escapeHtml(m.title)} (<code>${m.key}</code>)\n` +
        `• <b>Port:</b> <code>:${m.port}</code> | <b>WinSvc:</b> <code>${escapeHtml(m.serviceName || '-')}</code>\n` +
        `• <b>Thời gian:</b> ${nowStr}\n\n` +
        `👉 <b>Lệnh xử lý nhanh ngay trên Telegram:</b>\n` +
        `• Khởi động lại: <code>/restart/${m.key}</code>  (hoặc bấm /restart_${m.key})\n` +
        `• Bật lại: <code>/start/${m.key}</code>  (hoặc bấm /start_${m.key})\n` +
        `• Xem log: <code>/log/${m.key}</code>  (hoặc bấm /log_${m.key})\n` +
        `• Xem log lỗi: <code>/err/${m.key}</code>  (hoặc bấm /err_${m.key})`;
      sendTelegramMessage(msg).catch(() => {});
    } else if (prevUp === false && m.isUp && alertedDownSet.has(m.key) && telegramConfig.notifyOnRecover) {
      alertedDownSet.delete(m.key);
      const msg =
        `✅ <b>[TRAXECO MONITOR] SERVICE ĐÃ ONLINE TRỞ LẠI!</b>\n` +
        `━━━━━━━━━━━━━━━━━━━━\n` +
        `• <b>Service:</b> ${escapeHtml(m.title)} (<code>:${m.port}</code>)\n` +
        `• <b>PID:</b> <code>${m.pid || '-'}</code> | <b>Ping:</b> <code>${m.latencyMs || 1}ms</code>\n` +
        `• <b>Thời gian:</b> ${nowStr}`;
      sendTelegramMessage(msg).catch(() => {});
    }
  }
}

function buildTelegramHelpMessage() {
  const runnable = (latestSnapshot.modules && latestSnapshot.modules.length > 0 ? latestSnapshot.modules : MODULES).filter((m) => !m.isLibrary);
  const keysList = runnable.map((m) => {
    const icon = m.isUp ? '🟢' : '🔴';
    const actCmd = m.isUp ? `/restart_${m.key} | /stop_${m.key}` : `/start_${m.key}`;
    return (
      `${icon} <b>:${m.port}</b> <code>${m.key}</code> — ${escapeHtml(m.title)}\n` +
      `   👉 /info_${m.key} | ${actCmd} | /log_${m.key} | /err_${m.key}`
    );
  }).join('\n');

  return (
    `🤖 <b>TRAXECO SERVICE MANAGER BOT (@${tgBotUsername})</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    `📌 <b>1. Giám sát & Kiểm tra Hệ thống:</b>\n` +
    `• <code>/status</code> — Bảng trạng thái 🟢/🔴, PID, RAM, Uptime toàn bộ services\n` +
    `• <code>/server</code> — Thông số máy chủ vật lý (CPU, RAM Host, JDK, Tổng RAM JVM)\n` +
    `• <code>/events</code> — Xem 10 lịch sử sự kiện / thao tác mới nhất\n` +
    `• <code>/info/fgs</code> (hoặc chạm /info_fgs) — Xem chi tiết sâu 1 service (PID, Ping, .JAR, Routes)\n` +
    `• <code>/help</code> — Hiển thị bảng đầy đủ các tính năng này\n\n` +
    `⚡ <b>2. Điều khiển từng Service độc lập (Hỗ trợ cả dấu <code>/</code> hoặc <code>_</code>):</b>\n` +
    `• <code>/restart/fgs</code> (hoặc chạm /restart_fgs) — Restart riêng FGS (~3s)\n` +
    `• <code>/start/fgs</code> (hoặc chạm /start_fgs) — Bật riêng FGS\n` +
    `• <code>/stop/fgs</code> (hoặc chạm /stop_fgs) — Dừng riêng FGS\n\n` +
    `🚀 <b>3. Điều khiển Hàng loạt (Bulk Actions):</b>\n` +
    `• <code>/start/all</code> (hoặc chạm /start_all) — <b>Chỉ bật các service đang dừng</b>\n` +
    `• <code>/restart/all</code> (hoặc chạm /restart_all) — Restart toàn bộ các service đang chạy\n` +
    `• <code>/stop/all</code> (hoặc chạm /stop_all) — Dừng toàn bộ các service\n\n` +
    `📜 <b>4. Tra cứu & Xóa Log trực tiếp trên Telegram:</b>\n` +
    `• <code>/log/fgs</code> (hoặc chạm /log_fgs) — Xem 25 dòng log mới nhất của FGS\n` +
    `• <code>/err/fgs</code> (hoặc chạm /err_fgs) — Xem riêng log lỗi (Stderr / Exception)\n` +
    `• <code>/clearlog/fgs</code> (hoặc chạm /clearlog_fgs) — Xóa sạch log cũ của FGS\n\n` +
    `🔔 <b>5. Bật / Tắt Cảnh báo Tự động khi Bảo trì:</b>\n` +
    `• <code>/mute</code> — Tạm tắt thông báo tự động khi đang bảo trì\n` +
    `• <code>/unmute</code> — Bật lại cảnh báo tự động khi có service bị Down\n\n` +
    `🗂 <b>6. Danh sách ${runnable.length} Services & Lệnh chạm nhanh 1-Click:</b>\n` +
    keysList
  );
}

function buildTelegramStatusMessage() {
  const runnable = (latestSnapshot.modules || []).filter((m) => !m.isLibrary);
  const upCount = runnable.filter((m) => m.isUp).length;
  const stoppedCount = runnable.length - upCount;
  const totalRam = Math.round(runnable.reduce((s, m) => s + (m.ramMb || 0), 0));
  const lines = runnable.map((m) => {
    const icon = m.activeOp ? '🟡' : (m.isUp ? '🟢' : '🔴');
    const info = m.isUp
      ? `PID <code>${m.pid || '-'}</code> • <code>${m.ramMb || 0}MB</code> (👉 /restart_${m.key} | /log_${m.key})`
      : `<b>OFFLINE</b> (👉 /start_${m.key} | /err_${m.key})`;
    return `${icon} <b>:${m.port}</b> <code>${m.key}</code> — ${escapeHtml(m.shortName)}: ${info}`;
  });
  return (
    `📊 <b>TRẠNG THÁI HỆ THỐNG TRAXECO (${upCount}/${runnable.length} ONLINE)</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    lines.join('\n') +
    `\n━━━━━━━━━━━━━━━━━━━━\n` +
    `💻 <b>Tổng RAM Backend:</b> <code>${totalRam} MB</code> | <b>Host Free:</b> <code>${latestSnapshot.host?.freeMemGb || '-'} / ${latestSnapshot.host?.totalMemGb || '-'} GB</code>\n` +
    (stoppedCount > 0 ? `⚠️ Có <b>${stoppedCount}</b> service đang dừng 👉 Chạm /start_all để bật lại!\n` : '') +
    `💡 Chạm /help • /server • /events để xem thêm.`
  );
}

function buildTelegramServerMessage() {
  const runnable = (latestSnapshot.modules || []).filter((m) => !m.isLibrary);
  const upCount = runnable.filter((m) => m.isUp).length;
  const totalRam = Math.round(runnable.reduce((s, m) => s + (m.ramMb || 0), 0));
  const h = latestSnapshot.host || {};
  return (
    `🖥 <b>THÔNG SỐ MÁY CHỦ (SERVER HEALTH)</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    `• <b>Hostname:</b> <code>${escapeHtml(h.hostname || os.hostname())}</code>\n` +
    `• <b>CPU Threads:</b> <code>${h.cpus || os.cpus().length} vCores</code>\n` +
    `• <b>RAM Máy Chủ (Trống / Tổng):</b> <code>${h.freeMemGb || '-'} GB / ${h.totalMemGb || '-'} GB</code>\n` +
    `• <b>Tổng RAM ${upCount} JVM Services:</b> <code>${totalRam} MB</code>\n` +
    `• <b>Java Runtime:</b> <code>${escapeHtml(h.javaHome || JAVA_EXE)}</code>\n` +
    `• <b>Monitor Port:</b> <code>:${MONITOR_PORT}</code> | <b>Gateway Port:</b> <code>:8200</code>\n` +
    `• <b>Cảnh báo Down tự động:</b> ${telegramConfig.notifyOnDown ? '🟢 Đang BẬT (/mute để tắt)' : '🔴 Đang TẮT (/unmute để bật)'}`
  );
}

function buildTelegramEventsMessage() {
  const evs = (latestSnapshot.events || []).slice(0, 10);
  if (evs.length === 0) {
    return `⚡ <b>LỊCH SỬ THAO TÁC & SỰ KIỆN</b>\nChưa có sự kiện nào được ghi nhận.`;
  }
  const rows = evs.map((ev) => {
    const t = new Date(ev.timestamp).toLocaleTimeString('vi-VN', { hour12: false });
    const icon = ev.type === 'error' ? '🔴' : (ev.type === 'warn' ? '🟡' : (ev.type === 'success' ? '🟢' : '🔵'));
    return `${icon} <code>[${t}]</code> <b>[${escapeHtml((ev.key || 'SYS').toUpperCase())}]</b> ${escapeHtml(ev.message)}`;
  });
  return (
    `⚡ <b>10 SỰ KIỆN / THAO TÁC MỚI NHẤT</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    rows.join('\n')
  );
}

function buildTelegramServiceInfoMessage(mod) {
  const icon = mod.isUp ? '🟢 ONLINE' : '🔴 OFFLINE';
  const builtTime = mod.jarModifiedAt ? new Date(mod.jarModifiedAt).toLocaleString('vi-VN', { hour12: false }) : '-';
  return (
    `🔍 <b>CHI TIẾT SERVICE: ${escapeHtml(mod.title)}</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    `• <b>Mã (Key):</b> <code>${mod.key}</code> | <b>Module:</b> <code>${escapeHtml(mod.module)}</code>\n` +
    `• <b>Trạng thái:</b> <b>${icon}</b>\n` +
    `• <b>Port:</b> <code>:${mod.port}</code> | <b>Ping:</b> <code>${mod.latencyMs ? mod.latencyMs + 'ms' : '-'}</code>\n` +
    `• <b>PID:</b> <code>${mod.pid || '-'}</code> | <b>RAM:</b> <code>${mod.ramMb ? mod.ramMb + ' MB' : '-'}</code> (Max <code>${mod.xmx}</code>)\n` +
    `• <b>Windows Service:</b> <code>${escapeHtml(mod.serviceName || '-')}</code>\n` +
    `• <b>File .JAR:</b> <code>${escapeHtml(mod.jarName)}</code> (${mod.jarSizeMb ? mod.jarSizeMb + ' MB' : '-'} • Cập nhật: ${builtTime})\n` +
    `• <b>API Routes:</b> <code>${escapeHtml((mod.routes || []).join(', '))}</code>\n\n` +
    `👉 <b>Lệnh thao tác nhanh:</b>\n` +
    `• /restart_${mod.key} | /start_${mod.key} | /stop_${mod.key}\n` +
    `• /log_${mod.key} | /err_${mod.key} | /clearlog_${mod.key}`
  );
}

async function handleTelegramCommand(rawText, fromChatId) {
  const clean = String(rawText || '').trim().replace(/@[A-Za-z0-9_]+/g, '');
  if (!clean.startsWith('/')) return;

  // Hỗ trợ cả 3 cú pháp: /restart/fgs, /restart_fgs, và /restart fgs
  let cmd = '';
  let targetKey = '';
  const mSlash = clean.match(/^\/([a-zA-Z]+)\/([a-zA-Z0-9_-]+)$/);
  const mUnder = clean.match(/^\/([a-zA-Z]+)_([a-zA-Z0-9_-]+)$/);
  const mSpace = clean.match(/^\/([a-zA-Z]+)(?:\s+([a-zA-Z0-9_-]+))?$/);

  if (mSlash) {
    cmd = mSlash[1].toLowerCase();
    targetKey = mSlash[2].toLowerCase();
  } else if (mUnder) {
    cmd = mUnder[1].toLowerCase();
    targetKey = mUnder[2].toLowerCase();
  } else if (mSpace) {
    cmd = mSpace[1].toLowerCase();
    targetKey = (mSpace[2] || '').toLowerCase();
  } else {
    cmd = clean.slice(1).toLowerCase();
  }

  if (cmd === 'help' || cmd === 'menu' || (cmd === 'start' && !targetKey)) {
    await refreshTelemetry();
    const kb = [
      [
        { text: '📊 Xem Status', callback_data: '/status' },
        { text: '🖥 Máy Chủ (RAM/CPU)', callback_data: '/server' },
        { text: '⚡ Lịch Sử Events', callback_data: '/events' }
      ],
      [
        { text: '🔄 Restart FGS', callback_data: '/restart/fgs' },
        { text: '📜 Log FGS', callback_data: '/log/fgs' },
        { text: '🟢 Start Stopped', callback_data: '/start/all' }
      ]
    ];
    await sendTelegramMessage(buildTelegramHelpMessage(), fromChatId, kb);
    return;
  }

  if (cmd === 'status' || cmd === 'list' || cmd === 'ping') {
    await refreshTelemetry();
    const kb = [
      [
        { text: '🔄 Làm mới Status', callback_data: '/status' },
        { text: '🟢 Start Các App Dừng', callback_data: '/start/all' },
        { text: '📖 Bảng Lệnh /help', callback_data: '/help' }
      ]
    ];
    await sendTelegramMessage(buildTelegramStatusMessage(), fromChatId, kb);
    return;
  }

  if (cmd === 'server' || cmd === 'host' || cmd === 'ram') {
    await refreshTelemetry();
    await sendTelegramMessage(buildTelegramServerMessage(), fromChatId);
    return;
  }

  if (cmd === 'events' || cmd === 'history') {
    await refreshTelemetry();
    await sendTelegramMessage(buildTelegramEventsMessage(), fromChatId);
    return;
  }

  if (cmd === 'mute') {
    saveTelegramConfig({ notifyOnDown: false });
    await sendTelegramMessage(`🔕 Đã <b>TẠM TẮT</b> cảnh báo tự động khi Service Down (chế độ bảo trì).\n👉 Gõ <code>/unmute</code> để bật lại khi bảo trì xong!`, fromChatId);
    return;
  }

  if (cmd === 'unmute') {
    saveTelegramConfig({ notifyOnDown: true });
    await sendTelegramMessage(`🔔 Đã <b>BẬT LẠI</b> cảnh báo tự động khi có Service bị Down!`, fromChatId);
    return;
  }

  if (cmd === 'info' || cmd === 'detail') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng nhập kèm mã service! Ví dụ: <code>/info/fgs</code> (hoặc chạm /info_fgs)`, fromChatId);
      return;
    }
    await refreshTelemetry();
    const mod = (latestSnapshot.modules || []).find((m) => !m.isLibrary && m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code>. Gõ <code>/help</code> để xem danh sách mã!`, fromChatId);
      return;
    }
    const kb = [
      [
        { text: `🔄 Restart ${mod.shortName}`, callback_data: `/restart/${mod.key}` },
        mod.isUp
          ? { text: `⏹ Stop ${mod.shortName}`, callback_data: `/stop/${mod.key}` }
          : { text: `▶ Start ${mod.shortName}`, callback_data: `/start/${mod.key}` }
      ],
      [
        { text: '📜 Xem Live Log', callback_data: `/log/${mod.key}` },
        { text: '🚨 Xem Error Log', callback_data: `/err/${mod.key}` },
        { text: '🗑 Xóa Log', callback_data: `/clearlog/${mod.key}` }
      ]
    ];
    await sendTelegramMessage(buildTelegramServiceInfoMessage(mod), fromChatId, kb);
    return;
  }

  if (cmd === 'clearlog' || cmd === 'clearlogs') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng chỉ định mã service! Ví dụ: <code>/clearlog/fgs</code>`, fromChatId);
      return;
    }
    const mod = MODULES.find((m) => !m.isLibrary && m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code>!`, fromChatId);
      return;
    }
    buildLogs.set(mod.key, []);
    try { fs.writeFileSync(path.join(LOGS_DIR, `${mod.module}.out.log`), ''); } catch {}
    try { fs.writeFileSync(path.join(LOGS_DIR, `${mod.module}.err.log`), ''); } catch {}
    await sendTelegramMessage(`🗑 Đã xóa sạch log của <b>${escapeHtml(mod.title)}</b> (<code>:${mod.port}</code>)!`, fromChatId);
    return;
  }

  if (cmd === 'log' || cmd === 'logs' || cmd === 'err' || cmd === 'error') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng chỉ định mã service! Ví dụ: <code>/log/fgs</code> hoặc bấm /log_fgs`, fromChatId);
      return;
    }
    const mod = MODULES.find((m) => !m.isLibrary && m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code>. Gõ <code>/help</code> để xem danh sách mã!`, fromChatId);
      return;
    }
    const isErrOnly = cmd === 'err' || cmd === 'error';
    const outFile = path.join(LOGS_DIR, `${mod.module}.out.log`);
    const errFile = path.join(LOGS_DIR, `${mod.module}.err.log`);
    const lines = isErrOnly
      ? readTailLines(errFile, 25)
      : [...readTailLines(errFile, 10), ...readTailLines(outFile, 20)];
    const filtered = lines.filter((l) => l && l.trim().length > 0).slice(-25);
    const body = filtered.length > 0 ? escapeHtml(filtered.join('\n')).slice(-3200) : '(Chưa có dữ liệu log)';
    const msg =
      `📜 <b>${isErrOnly ? 'ERROR LOG' : 'LIVE LOG'}: ${escapeHtml(mod.title)} (:${mod.port})</b>\n` +
      `<pre>${body}</pre>\n` +
      `👉 Restart nhanh: <code>/restart/${mod.key}</code> (/restart_${mod.key})`;
    await sendTelegramMessage(msg, fromChatId);
    return;
  }

  if (cmd === 'restart' || cmd === 'start' || cmd === 'stop') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng nhập kèm mã service! Ví dụ: <code>/${cmd}/fgs</code> (hoặc bấm /${cmd}_fgs)`, fromChatId);
      return;
    }
    if (targetKey === 'all') {
      const bulkAct = `${cmd}-all`;
      await sendTelegramMessage(`⏳ Đang thực hiện lệnh <b>${bulkAct.toUpperCase()}</b> trên hệ thống TraxEco...`, fromChatId);
      await performBulkAction(bulkAct, { fromTelegram: true });
      await refreshTelemetry();
      await sendTelegramMessage(buildTelegramStatusMessage(), fromChatId);
      return;
    }
    const mod = MODULES.find((m) => !m.isLibrary && m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code>. Gõ <code>/help</code> để xem danh sách mã!`, fromChatId);
      return;
    }
    addEvent(mod.key, 'info', `[Telegram Bot] Nhận lệnh /${cmd}/${mod.key} từ Telegram.`);
    await sendTelegramMessage(`⏳ Đang thực hiện <b>${cmd.toUpperCase()}</b> cho service <b>${escapeHtml(mod.title)}</b> (Port <code>:${mod.port}</code>)...`, fromChatId);
    try {
      await performModuleAction(mod.key, cmd, { silentTelegram: true });
      await refreshTelemetry();
      const updated = (latestSnapshot.modules || []).find((m) => m.key === mod.key);
      if (cmd === 'stop') {
        await sendTelegramMessage(`⏹ Đã dừng service <b>${escapeHtml(mod.title)}</b> (Port <code>:${mod.port}</code>).\n👉 Bật lại bất cứ lúc nào: <code>/start/${mod.key}</code> (/start_${mod.key})`, fromChatId);
      } else {
        await sendTelegramMessage(
          `✅ <b>${cmd.toUpperCase()} THÀNH CÔNG!</b>\n` +
          `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>:${mod.port}</code>)\n` +
          `• <b>Trạng thái:</b> 🟢 ONLINE | <b>PID:</b> <code>${updated?.pid || '-'}</code> | <b>RAM:</b> <code>${updated?.ramMb || 0} MB</code>`,
          fromChatId
        );
      }
    } catch (e) {
      await sendTelegramMessage(`❌ Lỗi khi ${cmd} <b>${escapeHtml(mod.title)}</b>: <code>${escapeHtml(e.message)}</code>\n👉 Xem log lỗi: <code>/err/${mod.key}</code> (/err_${mod.key})`, fromChatId);
    }
    return;
  }

  await sendTelegramMessage(`❓ Lệnh không hợp lệ: <code>${escapeHtml(clean)}</code>\n👉 Gõ <code>/help</code> để xem danh sách lệnh hỗ trợ!`, fromChatId);
}

async function initAndPollTelegramBot() {
  if (telegramConfig.botToken) {
    try {
      const meRes = await fetch(`https://api.telegram.org/bot${telegramConfig.botToken}/getMe`);
      if (meRes.ok) {
        const meData = await meRes.json();
        if (meData.ok && meData.result) {
          tgBotConnected = true;
          tgBotUsername = meData.result.username || 'a1a_sync_bot';
        }
      }
      // Đăng ký menu gợi ý lệnh trên Telegram
      await fetch(`https://api.telegram.org/bot${telegramConfig.botToken}/setMyCommands`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          commands: [
            { command: 'help', description: 'Bảng đầy đủ tất cả tính năng & lệnh điều khiển' },
            { command: 'status', description: 'Xem trạng thái trực tiếp 10+ services (ONLINE/OFFLINE)' },
            { command: 'server', description: 'Xem thông số máy chủ (CPU, RAM Host, RAM JVM)' },
            { command: 'events', description: 'Xem 10 lịch sử sự kiện / thao tác gần nhất' },
            { command: 'start_all', description: 'Chỉ bật các service đang bị dừng' },
            { command: 'restart_fgs', description: 'Restart nhanh riêng FGS Warehouse (:8201)' },
            { command: 'log_fgs', description: 'Xem 25 dòng log mới nhất của FGS (:8201)' },
            { command: 'info_fgs', description: 'Xem chi tiết PID, Ping, JAR, Routes của FGS (:8201)' },
            { command: 'restart_fabric', description: 'Restart nhanh riêng Kho Vải (:8202)' },
            { command: 'restart_qcfb', description: 'Restart nhanh riêng QCFB (:8203)' },
            { command: 'restart_clinic', description: 'Restart nhanh riêng Phòng Y Tế (:8204)' },
            { command: 'restart_f2s', description: 'Restart nhanh riêng F2S Delivery (:8205)' },
            { command: 'restart_tcc', description: 'Restart nhanh riêng TCC Template (:8206)' },
            { command: 'restart_it', description: 'Restart nhanh riêng IT Inventory (:8207)' },
            { command: 'restart_rd', description: 'Restart nhanh riêng RD Material (:8208)' },
            { command: 'restart_coo', description: 'Restart nhanh riêng COO & QC-Acc (:8209)' },
            { command: 'mute', description: 'Tạm tắt cảnh báo tự động khi bảo trì' },
            { command: 'unmute', description: 'Bật lại cảnh báo tự động khi Service Down' }
          ]
        })
      });
    } catch {}
  }

  while (true) {
    try {
      if (telegramConfig.enabled && telegramConfig.botToken) {
        const url = `https://api.telegram.org/bot${telegramConfig.botToken}/getUpdates?offset=${tgLastUpdateId}&timeout=10`;
        const res = await fetch(url);
        if (res.ok) {
          tgBotConnected = true;
          const data = await res.json();
          if (data.ok && Array.isArray(data.result)) {
            for (const upd of data.result) {
              tgLastUpdateId = upd.update_id + 1;
              if (upd.callback_query) {
                const cb = upd.callback_query;
                const cbChatId = cb.message?.chat?.id ? String(cb.message.chat.id) : telegramConfig.chatId;
                fetch(`https://api.telegram.org/bot${telegramConfig.botToken}/answerCallbackQuery`, {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ callback_query_id: cb.id })
                }).catch(() => {});
                if (cb.data && String(cb.data).startsWith('/')) {
                  handleTelegramCommand(cb.data, cbChatId).catch(() => {});
                }
                continue;
              }
              const msg = upd.message || upd.edited_message;
              if (msg && msg.text && String(msg.text).trim().startsWith('/')) {
                const fromChatId = msg.chat?.id ? String(msg.chat.id) : telegramConfig.chatId;
                if (fromChatId && telegramConfig.chatId !== fromChatId) {
                  saveTelegramConfig({ chatId: fromChatId });
                }
                handleTelegramCommand(msg.text, fromChatId).catch(() => {});
              }
            }
          }
        }
      }
    } catch {}
    await new Promise((r) => setTimeout(r, 2000));
  }
}

initAndPollTelegramBot();

async function refreshTelemetry() {
  if (isRefreshing) return latestSnapshot;
  isRefreshing = true;
  try {
    const [{ stdout: netstatOut }, { stdout: tasklistOut }] = await Promise.all([
      execPromise('netstat -ano -p tcp'),
      execPromise('tasklist /FO CSV /NH /FI "IMAGENAME eq java.exe"')
    ]);

    const knownPorts = new Set(MODULES.filter((m) => !m.isLibrary && m.port).map((m) => Number(m.port)));
    const portToPid = new Map();
    for (const line of netstatOut.split(/\r?\n/)) {
      const m = line.trim().match(/^TCP\s+\S+:(\d+)\s+\S+\s+LISTENING\s+(\d+)$/i);
      if (m) {
        const p = Number(m[1]);
        const pid = Number(m[2]);
        if (knownPorts.has(p) && pid > 0) {
          portToPid.set(p, pid);
          if (!pidStartTimes.has(pid)) {
            pidStartTimes.set(pid, Date.now());
          }
        }
      }
    }

    const procMap = {};
    for (const line of tasklistOut.split(/\r?\n/)) {
      const trimmed = line.trim();
      if (!trimmed.startsWith('"')) continue;
      const parts = trimmed.split('","').map((s) => s.replace(/^"|"$/g, ''));
      if (parts.length >= 5) {
        const pid = Number(parts[1]);
        const memKb = Number(parts[4].replace(/[^\d]/g, '')) || 0;
        if (pid > 0) {
          const startedAt = pidStartTimes.get(pid) || Date.now();
          procMap[String(pid)] = {
            ramMb: +(memKb / 1024).toFixed(1),
            cpuSec: 0,
            uptimeSec: Math.max(1, Math.floor((Date.now() - startedAt) / 1000))
          };
        }
      }
    }

    const portChecks = await Promise.all(
      MODULES.filter((m) => !m.isLibrary).map(async (m) => {
        const res = await checkTcpPort(m.port, 220);
        return [m.port, res];
      })
    );
    const latencyMap = new Map(portChecks);

    const moduleList = MODULES.map((m) => {
      const jarFullPath = path.join(ROOT_DIR, m.jarRelPath);
      let jarExists = false;
      let jarSizeMb = null;
      let jarModifiedAt = null;
      try {
        const st = fs.statSync(jarFullPath);
        jarExists = true;
        jarSizeMb = +(st.size / (1024 * 1024)).toFixed(1);
        jarModifiedAt = st.mtime.toISOString();
      } catch {}

      const activeOp = activeOps.get(m.key) || null;

      if (m.isLibrary) {
        return {
          ...m,
          status: activeOp ? activeOp.toUpperCase() : (jarExists ? 'BUILT' : 'NOT_BUILT'),
          activeOp,
          pid: null,
          ramMb: null,
          cpuSec: null,
          uptimeSec: null,
          latencyMs: null,
          winServiceStatus: null,
          jarExists,
          jarSizeMb,
          jarModifiedAt
        };
      }

      const pid = portToPid.get(m.port) || null;
      const tcpInfo = latencyMap.get(m.port) || { open: false, latencyMs: null };
      const isUp = Boolean(pid || tcpInfo.open);
      const pInfo = pid && procMap[String(pid)] ? procMap[String(pid)] : null;

      let status = isUp ? 'ONLINE' : 'OFFLINE';
      if (activeOp) {
        status = activeOp.toUpperCase();
      }

      return {
        ...m,
        status,
        isUp,
        activeOp,
        pid,
        ramMb: pInfo ? pInfo.ramMb : null,
        cpuSec: pInfo ? pInfo.cpuSec : null,
        uptimeSec: pInfo ? pInfo.uptimeSec : null,
        latencyMs: tcpInfo.latencyMs,
        winServiceStatus: null,
        jarExists,
        jarSizeMb,
        jarModifiedAt
      };
    });

    latestSnapshot = {
      updatedAt: new Date().toISOString(),
      host: {
        hostname: os.hostname(),
        totalMemGb: +(os.totalmem() / 1073741824).toFixed(1),
        freeMemGb: +(os.freemem() / 1073741824).toFixed(1),
        cpus: os.cpus().length,
        javaHome: JAVA_HOME || 'System Default'
      },
      telegram: {
        enabled: Boolean(telegramConfig.enabled),
        chatId: telegramConfig.chatId || '',
        notifyOnDown: Boolean(telegramConfig.notifyOnDown),
        botConnected: tgBotConnected,
        botUsername: tgBotUsername
      },
      modules: moduleList,
      events: eventTimeline
    };

    checkServiceTransitionsForTelegram(moduleList);
  } catch (err) {
  } finally {
    isRefreshing = false;
  }
  return latestSnapshot;
}

setInterval(refreshTelemetry, 1500);
refreshTelemetry();

async function stopSingleService(mod) {
  if (mod.isLibrary) return;
  activeOps.set(mod.key, 'stopping');
  appendBuildLog(mod.key, `Stopping ${mod.module} (Port ${mod.port})...`);

  if (mod.serviceName) {
    await execPromise(`sc.exe stop "${mod.serviceName}"`);
  }

  const { stdout } = await execPromise('netstat -ano -p tcp');
  const pids = new Set();
  for (const line of stdout.split(/\r?\n/)) {
    const m = line.trim().match(new RegExp(`^TCP\\s+\\S+:${mod.port}\\s+\\S+\\s+LISTENING\\s+(\\d+)$`, 'i'));
    if (m && Number(m[1]) > 0) pids.add(Number(m[1]));
  }
  for (const pid of pids) {
    appendBuildLog(mod.key, `Killing process PID ${pid} on port ${mod.port}...`);
    await execPromise(`taskkill /F /PID ${pid}`);
    pidStartTimes.delete(pid);
  }

  const start = Date.now();
  while (Date.now() - start < 5000) {
    const { open } = await checkTcpPort(mod.port, 150);
    if (!open) break;
    await new Promise((r) => setTimeout(r, 150));
  }
  prevServiceUpState.set(mod.key, false);
  alertedDownSet.delete(mod.key);
}

async function startSingleService(mod) {
  if (mod.isLibrary) return;
  activeOps.set(mod.key, 'starting');

  const jarPath = path.join(DIST_DIR, mod.jarName);
  const targetJarPath = path.join(ROOT_DIR, mod.module, 'target', mod.jarName);
  if (!fs.existsSync(jarPath) && fs.existsSync(targetJarPath)) {
    fs.copyFileSync(targetJarPath, jarPath);
  }
  if (!fs.existsSync(jarPath)) {
    throw new Error(`JAR file not found: ${jarPath}. Please click 'Rebuild & Deploy' first.`);
  }

  // Shadow-copy to dist-services/runtime/<module>.run.jar so dist-services/<module>.jar is NEVER locked by Windows!
  if (!fs.existsSync(RUNTIME_DIR)) fs.mkdirSync(RUNTIME_DIR, { recursive: true });
  const runJarPath = path.join(RUNTIME_DIR, `${mod.module}.run.jar`);
  try {
    fs.copyFileSync(jarPath, runJarPath);
  } catch (e) {
    appendBuildLog(mod.key, `Warning copying runtime jar: ${e.message}`);
  }

  const { stdout: scOut } = await execPromise(`sc.exe query "${mod.serviceName}"`);
  const hasWinService = scOut && scOut.includes('SERVICE_NAME');

  if (hasWinService) {
    appendBuildLog(mod.key, `Starting Windows Service [${mod.serviceName}] on port ${mod.port}...`);
    await execPromise(`sc.exe start "${mod.serviceName}"`);
  } else {
    const outLogPath = path.join(LOGS_DIR, `${mod.module}.out.log`);
    const errLogPath = path.join(LOGS_DIR, `${mod.module}.err.log`);
    const outFd = fs.openSync(outLogPath, 'a');
    const errFd = fs.openSync(errLogPath, 'a');

    const args = [
      '-Xms128m',
      `-Xmx${mod.xmx || '512m'}`,
      '-Dfile.encoding=UTF-8',
      `-Dserver.port=${mod.port}`,
      '-jar',
      fs.existsSync(runJarPath) ? runJarPath : jarPath
    ];

    appendBuildLog(mod.key, `Spawning JVM on port ${mod.port}: "${JAVA_EXE}" ${args.join(' ')}`);
    const child = spawn(JAVA_EXE, args, {
      cwd: ROOT_DIR,
      detached: true,
      windowsHide: true,
      stdio: ['ignore', outFd, errFd],
      env: {
        ...process.env,
        ...(JAVA_HOME ? { JAVA_HOME, PATH: `${path.join(JAVA_HOME, 'bin')};${process.env.PATH}` } : {})
      }
    });
    child.unref();
    try { fs.closeSync(outFd); } catch {}
    try { fs.closeSync(errFd); } catch {}
  }

  const startWait = Date.now();
  while (Date.now() - startWait < 90000) {
    const { open } = await checkTcpPort(mod.port, 200);
    if (open) {
      const elapsed = ((Date.now() - startWait) / 1000).toFixed(1);
      prevServiceUpState.set(mod.key, true);
      alertedDownSet.delete(mod.key);
      appendBuildLog(mod.key, `SUCCESS: ${mod.module} is ONLINE on port ${mod.port} in ${elapsed}s!`);
      return elapsed;
    }
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error(`Timeout waiting for port ${mod.port} to listen. Check service logs.`);
}

function runMavenCommand(modKey, mavenArgs) {
  return new Promise((resolve, reject) => {
    if (!fs.existsSync(MAVEN_CMD)) {
      reject(new Error(`Maven not found at ${MAVEN_CMD}. On production server without source code, use 'Upload .jar' or copy .jar to dist-services\\ and click Restart.`));
      return;
    }
    const env = {
      ...process.env,
      ...(JAVA_HOME ? { JAVA_HOME, PATH: `${path.join(JAVA_HOME, 'bin')};${process.env.PATH}` } : {})
    };
    appendBuildLog(modKey, `Running Maven: mvn ${mavenArgs.join(' ')}`);
    const proc = spawn('cmd.exe', ['/c', MAVEN_CMD, ...mavenArgs], {
      cwd: ROOT_DIR,
      windowsHide: true,
      env
    });
    proc.stdout.on('data', (d) => appendBuildLog(modKey, d.toString()));
    proc.stderr.on('data', (d) => appendBuildLog(modKey, d.toString()));
    proc.on('close', (code) => {
      if (code === 0) resolve();
      else reject(new Error(`Maven exited with code ${code}`));
    });
    proc.on('error', (err) => reject(err));
  });
}

async function performModuleAction(modKey, action, options = {}) {
  const mod = MODULES.find((m) => m.key === modKey);
  if (!mod) throw new Error(`Unknown module: ${modKey}`);
  if (activeOps.has(mod.key)) {
    throw new Error(`Module ${mod.module} is currently busy (${activeOps.get(mod.key)})`);
  }

  const silentTelegram = Boolean(options.silentTelegram);
  const startTs = Date.now();
  try {
    if (action === 'stop') {
      addEvent(mod.key, 'warn', `Stopping ${mod.title} (Port ${mod.port})...`);
      await stopSingleService(mod);
      addEvent(mod.key, 'info', `Stopped ${mod.title} (Port ${mod.port}).`);
      if (!silentTelegram) {
        sendTelegramMessage(
          `⏹ <b>[WEB MONITOR] ĐÃ DỪNG SERVICE</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>${mod.key}</code>)\n` +
          `• <b>Port:</b> <code>:${mod.port}</code> — 🔴 <b>OFFLINE</b>\n` +
          `👉 Bật lại từ Telegram: <code>/start/${mod.key}</code> (/start_${mod.key})`
        ).catch(() => {});
      }
    } else if (action === 'start') {
      addEvent(mod.key, 'info', `Starting ${mod.title} (Port ${mod.port})...`);
      const elapsed = await startSingleService(mod);
      addEvent(mod.key, 'success', `${mod.title} (Port ${mod.port}) is ONLINE in ${elapsed}s.`);
      if (!silentTelegram) {
        sendTelegramMessage(
          `▶️ <b>[WEB MONITOR] ĐÃ BẬT SERVICE THÀNH CÔNG</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>${mod.key}</code>)\n` +
          `• <b>Port:</b> <code>:${mod.port}</code> — 🟢 <b>ONLINE</b> (sau <code>${elapsed}s</code>)\n` +
          `👉 Xem chi tiết: /info_${mod.key} | Xem log: /log_${mod.key}`
        ).catch(() => {});
      }
    } else if (action === 'restart') {
      addEvent(mod.key, 'info', `Restarting ONLY ${mod.title} (Port ${mod.port})...`);
      await stopSingleService(mod);
      const elapsed = await startSingleService(mod);
      addEvent(mod.key, 'success', `Restarted ${mod.title} (Port ${mod.port}) in ${elapsed}s (Other services untouched).`);
      if (!silentTelegram) {
        sendTelegramMessage(
          `🔄 <b>[WEB MONITOR] ĐÃ RESTART SERVICE THÀNH CÔNG</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>${mod.key}</code>)\n` +
          `• <b>Port:</b> <code>:${mod.port}</code> — 🟢 <b>ONLINE</b> (sau <code>${elapsed}s</code>)\n` +
          `👉 Xem chi tiết: /info_${mod.key} | Xem log: /log_${mod.key}`
        ).catch(() => {});
      }
    } else if (action === 'rebuild') {
      activeOps.set(mod.key, 'building');
      if (mod.isLibrary) {
        addEvent(mod.key, 'info', `Building & installing shared library ${mod.module}...`);
        await runMavenCommand(mod.key, ['install', '-N', '-q']);
        await runMavenCommand(mod.key, ['install', '-pl', 'traxeco-common', '-DskipTests']);
        const totalSec = ((Date.now() - startTs) / 1000).toFixed(1);
        addEvent(mod.key, 'success', `Built & installed ${mod.module} in ${totalSec}s.`);
        if (!silentTelegram) {
          sendTelegramMessage(
            `⚡ <b>[WEB MONITOR] ĐÃ BUILD SHARED LIBRARY</b>\n` +
            `• <b>Module:</b> <code>${escapeHtml(mod.module)}</code> (Hoàn tất sau <code>${totalSec}s</code>)`
          ).catch(() => {});
        }
      } else {
        addEvent(mod.key, 'info', `Rebuilding & hot-deploying ${mod.title} (${mod.module})...`);
        const m2Common = path.join(os.homedir(), '.m2', 'repository', 'com', 'trax', 'traxeco-common', '0.0.1-SNAPSHOT', 'traxeco-common-0.0.1-SNAPSHOT.jar');
        if (!fs.existsSync(m2Common)) {
          await runMavenCommand(mod.key, ['install', '-N', '-q']);
          await runMavenCommand(mod.key, ['install', '-pl', `traxeco-common,${mod.module}`, '-DskipTests']);
        } else {
          await runMavenCommand(mod.key, ['package', '-pl', mod.module, '-DskipTests']);
        }
        const builtJar = path.join(ROOT_DIR, mod.module, 'target', mod.jarName);
        const distJar = path.join(DIST_DIR, mod.jarName);
        fs.copyFileSync(builtJar, distJar);
        appendBuildLog(mod.key, `Updated ${mod.jarName} in dist-services\\`);
        await stopSingleService(mod);
        await startSingleService(mod);
        const totalSec = ((Date.now() - startTs) / 1000).toFixed(1);
        addEvent(mod.key, 'success', `Rebuilt & hot-deployed ${mod.title} (Port ${mod.port}) in ${totalSec}s!`);
        if (!silentTelegram) {
          sendTelegramMessage(
            `⚡ <b>[WEB MONITOR] REBUILD & HOT-DEPLOY THÀNH CÔNG</b>\n` +
            `━━━━━━━━━━━━━━━━━━━━\n` +
            `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>${mod.key}</code>)\n` +
            `• <b>Port:</b> <code>:${mod.port}</code> — 🟢 <b>ONLINE</b> (Tổng thời gian: <code>${totalSec}s</code>)\n` +
            `👉 Xem chi tiết: /info_${mod.key} | Xem log: /log_${mod.key}`
          ).catch(() => {});
        }
      }
    }
  } catch (err) {
    appendBuildLog(mod.key, `ERROR: ${err.message}`);
    addEvent(mod.key, 'error', `${mod.title} (${action}) failed: ${err.message}`);
    if (!silentTelegram) {
      sendTelegramMessage(
        `❌ <b>[WEB MONITOR] LỖI THAO TÁC SERVICE (${escapeHtml(String(action).toUpperCase())})</b>\n` +
        `━━━━━━━━━━━━━━━━━━━━\n` +
        `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>:${mod.port}</code>)\n` +
        `• <b>Lỗi:</b> <code>${escapeHtml(err.message)}</code>\n` +
        `👉 Xem log lỗi: /err_${mod.key} | Thử lại: /restart_${mod.key}`
      ).catch(() => {});
    }
    throw err;
  } finally {
    activeOps.delete(mod.key);
    await refreshTelemetry();
  }
}

async function performBulkAction(action, options = {}) {
  const fromTelegram = Boolean(options.fromTelegram);
  const runnable = MODULES.filter((m) => !m.isLibrary);
  if (action === 'start-all') {
    const stoppedMods = [];
    for (const mod of runnable) {
      const { open } = await checkTcpPort(mod.port, 150);
      if (!open && !activeOps.has(mod.key)) {
        stoppedMods.push(mod);
      }
    }
    if (stoppedMods.length === 0) {
      addEvent('system', 'info', 'Tất cả services đều đang chạy (ONLINE), không có service nào cần Start.');
      return;
    }
    const names = stoppedMods.map((m) => m.shortName).join(', ');
    addEvent('system', 'info', `Đang khởi động ${stoppedMods.length} service đang dừng: ${names}...`);
    if (!fromTelegram) {
      sendTelegramMessage(
        `▶️ <b>[WEB MONITOR] ĐANG BẬT ${stoppedMods.length} SERVICE ĐANG DỪNG</b>\n` +
        `• <b>Danh sách:</b> <code>${escapeHtml(names)}</code>`
      ).catch(() => {});
    }
    for (const mod of stoppedMods) {
      await performModuleAction(mod.key, 'start', { silentTelegram: true }).catch(() => {});
    }
    await refreshTelemetry();
    if (!fromTelegram) {
      sendTelegramMessage(buildTelegramStatusMessage()).catch(() => {});
    }
  } else if (action === 'stop-all') {
    addEvent('system', 'warn', `Stopping all ${runnable.length} TraxEco modular services...`);
    if (!fromTelegram) {
      sendTelegramMessage(`⏹ <b>[WEB MONITOR] ĐANG DỪNG TOÀN BỘ ${runnable.length} SERVICES...</b>`).catch(() => {});
    }
    await Promise.all(
      runnable.map((mod) => (!activeOps.has(mod.key) ? performModuleAction(mod.key, 'stop', { silentTelegram: true }).catch(() => {}) : Promise.resolve()))
    );
    await refreshTelemetry();
    if (!fromTelegram) {
      sendTelegramMessage(buildTelegramStatusMessage()).catch(() => {});
    }
  } else if (action === 'restart-all') {
    addEvent('system', 'info', `Restarting all ${runnable.length} TraxEco modular services...`);
    if (!fromTelegram) {
      sendTelegramMessage(`🔄 <b>[WEB MONITOR] ĐANG RESTART TOÀN BỘ ${runnable.length} SERVICES...</b>`).catch(() => {});
    }
    for (const mod of runnable) {
      if (!activeOps.has(mod.key)) {
        await performModuleAction(mod.key, 'restart', { silentTelegram: true }).catch(() => {});
      }
    }
    await refreshTelemetry();
    if (!fromTelegram) {
      sendTelegramMessage(buildTelegramStatusMessage()).catch(() => {});
    }
  } else if (action === 'build-all') {
    addEvent('system', 'info', 'Building all 11 Maven modules (mvn clean install -DskipTests)...');
    activeOps.set('common', 'building');
    try {
      await runMavenCommand('common', ['clean', 'install', '-DskipTests']);
      for (const mod of runnable) {
        const srcJar = path.join(ROOT_DIR, mod.module, 'target', mod.jarName);
        const dstJar = path.join(DIST_DIR, mod.jarName);
        if (fs.existsSync(srcJar)) fs.copyFileSync(srcJar, dstJar);
      }
      addEvent('system', 'success', 'All 11 modules built and copied to dist-services\\ successfully!');
    } catch (e) {
      addEvent('system', 'error', `Build All failed: ${e.message}`);
    } finally {
      activeOps.delete('common');
      await refreshTelemetry();
    }
  }
}

function readTailLines(filePath, maxLines = 220) {
  try {
    if (!fs.existsSync(filePath)) return [];
    const stat = fs.statSync(filePath);
    const readSize = Math.min(stat.size, 160 * 1024);
    const fd = fs.openSync(filePath, 'r');
    const buf = Buffer.alloc(readSize);
    fs.readSync(fd, buf, 0, readSize, stat.size - readSize);
    fs.closeSync(fd);
    const lines = buf.toString('utf8').split(/\r?\n/);
    return lines.slice(-maxLines);
  } catch {
    return [];
  }
}

function sendJson(res, status, data) {
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Access-Control-Allow-Origin': '*',
    'Cache-Control': 'no-store'
  });
  res.end(JSON.stringify(data));
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${MONITOR_PORT}`);

  if (req.method === 'OPTIONS') {
    res.writeHead(200, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Methods': 'GET, POST, DELETE, OPTIONS',
      'Access-Control-Allow-Headers': '*'
    });
    res.end();
    return;
  }

  if (req.method === 'GET' && (url.pathname === '/' || url.pathname === '/index.html')) {
    const htmlPath = path.join(__dirname, 'index.html');
    const html = fs.readFileSync(htmlPath, 'utf8');
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
    res.end(html);
    return;
  }

  if (req.method === 'GET' && url.pathname === '/api/status') {
    sendJson(res, 200, latestSnapshot);
    return;
  }

  if (req.method === 'GET' && url.pathname === '/api/logs') {
    const key = url.searchParams.get('key') || 'gateway';
    const mod = MODULES.find((m) => m.key === key);
    if (!mod) {
      sendJson(res, 404, { error: 'Unknown module' });
      return;
    }
    const outFile = path.join(LOGS_DIR, `${mod.module}.out.log`);
    const errFile = path.join(LOGS_DIR, `${mod.module}.err.log`);
    const outLines = mod.isLibrary ? [] : readTailLines(outFile, 250);
    const errLines = mod.isLibrary ? [] : readTailLines(errFile, 120);
    const bLines = buildLogs.get(mod.key) || [];
    sendJson(res, 200, {
      key: mod.key,
      module: mod.module,
      title: mod.title,
      port: mod.port,
      buildLogs: bLines,
      outLogs: outLines,
      errLogs: errLines
    });
    return;
  }

  if (req.method === 'POST' && url.pathname === '/api/logs/clear') {
    const key = url.searchParams.get('key') || '';
    const mod = MODULES.find((m) => m.key === key);
    if (mod) {
      buildLogs.set(mod.key, []);
      if (!mod.isLibrary) {
        const outFile = path.join(LOGS_DIR, `${mod.module}.out.log`);
        const errFile = path.join(LOGS_DIR, `${mod.module}.err.log`);
        try { if (fs.existsSync(outFile)) fs.writeFileSync(outFile, ''); } catch {}
        try { if (fs.existsSync(errFile)) fs.writeFileSync(errFile, ''); } catch {}
      }
      addEvent(mod.key, 'info', `Đã xóa log của service [${mod.title}] (Port :${mod.port}).`);
      sendTelegramMessage(
        `🧹 <b>[WEB MONITOR] ĐÃ XÓA LOG SERVICE</b>\n` +
        `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>:${mod.port}</code>)`
      ).catch(() => {});
    }
    sendJson(res, 200, { ok: true });
    return;
  }

  // Upload a new .jar file directly from browser and auto-restart that single module!
  if (req.method === 'POST' && url.pathname === '/api/upload-jar') {
    const key = url.searchParams.get('key') || '';
    const mod = MODULES.find((m) => m.key === key && !m.isLibrary);
    if (!mod) {
      sendJson(res, 400, { error: 'Invalid module key for JAR upload' });
      return;
    }
    const destJar = path.join(DIST_DIR, mod.jarName);
    const tmpJar = destJar + '.uploading';
    const writeStream = fs.createWriteStream(tmpJar);
    let uploadedBytes = 0;
    req.on('data', (chunk) => {
      uploadedBytes += chunk.length;
      writeStream.write(chunk);
    });
    req.on('end', () => {
      writeStream.end(async () => {
        try {
          fs.renameSync(tmpJar, destJar);
          const mb = (uploadedBytes / (1024 * 1024)).toFixed(1);
          appendBuildLog(mod.key, `Uploaded new ${mod.jarName} (${mb} MB) via Web Monitor.`);
          addEvent(mod.key, 'info', `Uploaded new ${mod.jarName} (${mb} MB). Auto-restarting ${mod.title}...`);
          sendTelegramMessage(
            `📤 <b>[WEB MONITOR] ĐÃ UPLOAD FILE .JAR MỚI</b>\n` +
            `━━━━━━━━━━━━━━━━━━━━\n` +
            `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>${mod.key}</code>)\n` +
            `• <b>File .JAR:</b> <code>${escapeHtml(mod.jarName)}</code> (<b>${mb} MB</b>)\n` +
            `• <b>Port:</b> <code>:${mod.port}</code>\n` +
            `• <b>Trạng thái:</b> ⏳ Đang tự động Restart lại riêng service này...`
          ).catch(() => {});
          performModuleAction(mod.key, 'restart').catch(() => {});
          sendJson(res, 200, { ok: true, sizeMb: mb });
        } catch (err) {
          sendJson(res, 500, { error: err.message });
        }
      });
    });
    req.on('error', (err) => {
      try { writeStream.destroy(); } catch {}
      sendJson(res, 500, { error: err.message });
    });
    return;
  }

  if (req.method === 'POST' && url.pathname === '/api/action') {
    let bodyStr = '';
    req.on('data', (chunk) => { bodyStr += chunk; });
    req.on('end', () => {
      try {
        const { key, action } = JSON.parse(bodyStr || '{}');
        if (key === 'all') {
          performBulkAction(action).catch(() => {});
          sendJson(res, 200, { accepted: true, key, action });
          return;
        }
        performModuleAction(key, action).catch(() => {});
        sendJson(res, 200, { accepted: true, key, action });
      } catch (e) {
        sendJson(res, 400, { error: e.message });
      }
    });
    return;
  }

  if (req.method === 'POST' && url.pathname === '/api/services/save') {
    let bodyStr = '';
    req.on('data', (chunk) => { bodyStr += chunk; });
    req.on('end', async () => {
      try {
        const payload = JSON.parse(bodyStr || '{}');
        const key = String(payload.key || '').trim().toLowerCase().replace(/[^a-z0-9_-]/g, '');
        const title = String(payload.title || '').trim();
        const port = Number(payload.port);
        if (!key || !title || !port || port < 1024 || port > 65535) {
          sendJson(res, 400, { error: 'Vui lòng nhập đầy đủ Key, Tên hiển thị và Port hợp lệ (1024-65535)!' });
          return;
        }
        if (port === 8100 || port === MONITOR_PORT) {
          sendJson(res, 400, { error: `Port ${port} đã được đặt riêng (8100 của BE cũ / ${MONITOR_PORT} của Monitor)!` });
          return;
        }
        const conflict = MODULES.find((m) => !m.isLibrary && Number(m.port) === port && m.key !== key);
        if (conflict) {
          sendJson(res, 400, { error: `Port ${port} đang được sử dụng bởi service [${conflict.title}]!` });
          return;
        }

        const shortName = String(payload.shortName || key.toUpperCase()).trim();
        const moduleName = String(payload.module || `traxeco-${key}`).trim();
        let jarName = String(payload.jarName || `${moduleName}.jar`).trim();
        if (!jarName.toLowerCase().endsWith('.jar')) jarName += '.jar';
        const serviceName = String(payload.serviceName || `TraxEco-${shortName.replace(/[^A-Za-z0-9]/g, '')}`).trim();
        const xmx = String(payload.xmx || '512m').trim();
        const color = String(payload.color || '#06b6d4').trim();
        const routes = Array.isArray(payload.routes)
          ? payload.routes.map((r) => String(r).trim()).filter(Boolean)
          : String(payload.routes || `/api/${key}/**`).split(',').map((r) => r.trim()).filter(Boolean);

        const existingIdx = MODULES.findIndex((m) => m.key === key);
        const isBuiltIn = existingIdx >= 0 ? Boolean(MODULES[existingIdx].isBuiltIn) : false;

        const newEntry = {
          key,
          isBuiltIn,
          isLibrary: false,
          module: moduleName,
          title,
          shortName,
          serviceName,
          port,
          jarName,
          jarRelPath: `dist-services/${jarName}`,
          xmx,
          color,
          routes
        };

        if (existingIdx >= 0) {
          MODULES[existingIdx] = newEntry;
          addEvent(key, 'info', `Đã cập nhật cấu hình service [${title}] (Port :${port}, Routes: ${routes.join(', ')})`);
          sendTelegramMessage(
            `✏️ <b>[WEB MONITOR] ĐÃ SỬA CẤU HÌNH SERVICE</b>\n` +
            `━━━━━━━━━━━━━━━━━━━━\n` +
            `• <b>Service:</b> ${escapeHtml(title)} (<code>${key}</code>)\n` +
            `• <b>Port:</b> <code>:${port}</code> | <b>Max RAM:</b> <code>${escapeHtml(xmx)}</code>\n` +
            `• <b>File .JAR:</b> <code>dist-services/${escapeHtml(jarName)}</code>\n` +
            `• <b>API Routes:</b> <code>${escapeHtml(routes.join(', '))}</code>\n` +
            `👉 Xem chi tiết: /info_${key} | Restart: /restart_${key}`
          ).catch(() => {});
        } else {
          MODULES.push(newEntry);
          addEvent(key, 'success', `Đã thêm service mới [${title}] tại Port :${port} (Routes: ${routes.join(', ')})`);
          sendTelegramMessage(
            `➕ <b>[WEB MONITOR] ĐÃ THÊM SERVICE MỚI VÀO HỆ THỐNG</b>\n` +
            `━━━━━━━━━━━━━━━━━━━━\n` +
            `• <b>Service:</b> ${escapeHtml(title)} (<code>${key}</code>)\n` +
            `• <b>Port:</b> <code>:${port}</code> | <b>Max RAM:</b> <code>${escapeHtml(xmx)}</code>\n` +
            `• <b>File .JAR:</b> <code>dist-services/${escapeHtml(jarName)}</code>\n` +
            `• <b>API Routes:</b> <code>${escapeHtml(routes.join(', '))}</code>\n` +
            `👉 Kiểm tra: /info_${key} | Bật service: /start_${key}`
          ).catch(() => {});
        }

        saveModulesRegistry(MODULES);

        if (payload.installWinService) {
          const hostExe = path.join(ROOT_DIR, 'TraxEcoServiceHost.exe');
          if (fs.existsSync(hostExe)) {
            const binPath = `"${hostExe}" "${serviceName}" ${port} "dist-services\\${jarName}" ${xmx} "${moduleName}"`;
            await execPromise(`sc.exe create "${serviceName}" binPath= "${binPath.replace(/"/g, '\\"')}" DisplayName= "TraxEco - ${title} (Port ${port})" start= auto`);
            await execPromise(`sc.exe description "${serviceName}" "TraxEco Modular Service (${jarName} on port ${port})"`);
            await execPromise(`sc.exe failure "${serviceName}" reset= 86400 actions= restart/3000/restart/5000/restart/10000`);
            addEvent(key, 'info', `Đã đăng ký Windows Service [${serviceName}] trong services.msc.`);
          }
        }

        await refreshTelemetry();
        sendJson(res, 200, { ok: true, service: newEntry });
      } catch (e) {
        sendJson(res, 400, { error: e.message });
      }
    });
    return;
  }

  if (req.method === 'POST' && url.pathname === '/api/services/delete') {
    let bodyStr = '';
    req.on('data', (chunk) => { bodyStr += chunk; });
    req.on('end', async () => {
      try {
        const { key } = JSON.parse(bodyStr || '{}');
        const idx = MODULES.findIndex((m) => m.key === key);
        if (idx < 0) {
          sendJson(res, 404, { error: 'Không tìm thấy service!' });
          return;
        }
        const mod = MODULES[idx];
        if (mod.key === 'gateway') {
          sendJson(res, 400, { error: 'Không thể xóa Core Gateway (:8200)!' });
          return;
        }
        await stopSingleService(mod);
        if (mod.serviceName) {
          await execPromise(`sc.exe delete "${mod.serviceName}"`);
        }
        MODULES.splice(idx, 1);
        prevServiceUpState.delete(mod.key);
        alertedDownSet.delete(mod.key);
        saveModulesRegistry(MODULES);
        addEvent('system', 'warn', `Đã xóa service [${mod.title}] (Port :${mod.port}) khỏi danh sách quản lý.`);
        const remainingCount = MODULES.filter((m) => !m.isLibrary).length;
        sendTelegramMessage(
          `🗑 <b>[WEB MONITOR] ĐÃ XÓA SERVICE KHỎI HỆ THỐNG</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Service đã xóa:</b> ${escapeHtml(mod.title)} (<code>${mod.key}</code>)\n` +
          `• <b>Port giải phóng:</b> <code>:${mod.port}</code>\n` +
          `• <b>File .JAR:</b> <code>${escapeHtml(mod.jarName)}</code>\n` +
          `• <b>Tổng số service còn lại:</b> <b>${remainingCount} services</b>\n` +
          `👉 Xem trạng thái hệ thống: /status`
        ).catch(() => {});
        await refreshTelemetry();
        sendJson(res, 200, { ok: true });
      } catch (e) {
        sendJson(res, 400, { error: e.message });
      }
    });
    return;
  }

  if (req.method === 'GET' && url.pathname === '/api/telegram/config') {
    sendJson(res, 200, { ...telegramConfig, botConnected: tgBotConnected, botUsername: tgBotUsername });
    return;
  }

  if (req.method === 'POST' && url.pathname === '/api/telegram/config') {
    let bodyStr = '';
    req.on('data', (chunk) => { bodyStr += chunk; });
    req.on('end', async () => {
      try {
        const body = JSON.parse(bodyStr || '{}');
        saveTelegramConfig({
          enabled: Boolean(body.enabled),
          botToken: String(body.botToken || '').trim(),
          chatId: String(body.chatId || '').trim(),
          proxyUrl: String(body.proxyUrl || '').trim(),
          notifyOnDown: Boolean(body.notifyOnDown),
          notifyOnRecover: Boolean(body.notifyOnRecover)
        });
        addEvent('system', 'info', `Đã cập nhật cấu hình Telegram Bot (Chat ID: ${telegramConfig.chatId}).`);
        await refreshTelemetry();
        sendJson(res, 200, { ok: true, config: telegramConfig });
      } catch (e) {
        sendJson(res, 400, { error: e.message });
      }
    });
    return;
  }

  if (req.method === 'POST' && url.pathname === '/api/telegram/test') {
    await refreshTelemetry();
    const ok = await sendTelegramMessage(
      `🔔 <b>[TRAXECO MONITOR] KẾT NỐI TELEGRAM BOT THÀNH CÔNG!</b>\n\n` +
      buildTelegramStatusMessage() +
      `\n\n` +
      buildTelegramHelpMessage()
    );
    if (ok) {
      addEvent('system', 'success', `Đã gửi tin nhắn Test + Hướng dẫn lệnh (/help) tới Telegram (Chat ID: ${telegramConfig.chatId})!`);
      sendJson(res, 200, { ok: true });
    } else {
      sendJson(res, 500, { error: 'Không gửi được tin nhắn Telegram. Vui lòng kiểm tra Bot Token và Chat ID!' });
    }
    return;
  }

  sendJson(res, 404, { error: 'Not found' });
});

server.listen(MONITOR_PORT, '0.0.0.0', () => {
  console.log(`===================================================================`);
  console.log(` TraxEco Modular Service Manager & Monitor listening on port ${MONITOR_PORT}`);
  console.log(` Dashboard URL: http://localhost:${MONITOR_PORT}`);
  console.log(` Gateway Port : 8200 | Child Services: 8201..8209`);
  console.log(`===================================================================`);
  if (process.argv.includes('--auto-start')) {
    setTimeout(() => {
      performBulkAction('start-all').catch(() => {});
    }, 800);
  }
});
