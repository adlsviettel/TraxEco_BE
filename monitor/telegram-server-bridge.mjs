import dns from 'node:dns';
dns.setDefaultResultOrder('ipv4first');

const SERVER_URL = process.env.REMOTE_MONITOR_URL || 'http://192.168.14.10:8099';
const BOT_TOKEN = '9112370530:AAFkw4F42I-gcHzQKlO6g8FZHMq0IvN5qAw';
const DEFAULT_CHAT_ID = '6432191273';
const PROXY_URL = 'https://script.google.com/macros/s/AKfycbzcSyUQuxwxh6Vl50agelBhkwBXWC7DbIJrlxgsY0KMdeR9U6QGPdOINlI7l6usCMRHsQ/exec';

let lastUpdateId = 0;
let activeChatId = DEFAULT_CHAT_ID;
const seenEventKeys = new Set();
let initializedEvents = false;
const activeTelegramOps = new Set();

function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

async function fetchServerJson(path, options = {}) {
  const res = await fetch(`${SERVER_URL}${path}`, {
    ...options,
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) }
  });
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}`);
  }
  return await res.json();
}

function stripHtmlTags(str) {
  return String(str || '')
    .replace(/<\/?(?:b|strong|i|em|u|s|code|pre|a)[^>]*>/gi, '')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&');
}

async function sendTelegramMessage(text, targetChatId = null, inlineKeyboard = null) {
  const chatId = targetChatId || activeChatId || DEFAULT_CHAT_ID;
  const cleanText = stripHtmlTags(text);
  const payload = {
    chat_id: chatId,
    text: cleanText,
    disable_web_page_preview: true
  };
  if (inlineKeyboard) {
    payload.reply_markup = { inline_keyboard: inlineKeyboard };
  }

  try {
    const res = await fetch(`https://api.telegram.org/bot${BOT_TOKEN}/sendMessage`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    });
    if (res.ok) return true;
  } catch {}

  if (PROXY_URL) {
    try {
      const res = await fetch(PROXY_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          token: BOT_TOKEN,
          bot_token: BOT_TOKEN,
          chat_id: chatId,
          text: cleanText
        })
      });
      if (res.ok) return true;
    } catch {}
  }
  return false;
}

function buildStatusMessage(statusData) {
  const mods = (statusData.modules || []).filter((m) => !m.isLibrary);
  const upCount = mods.filter((m) => m.isUp).length;
  const stoppedCount = mods.length - upCount;
  const totalRam = mods.reduce((sum, m) => sum + (Number(m.ramMb) || 0), 0);

  const lines = mods.map((m) => {
    const icon = m.activeOp ? '🟡' : m.isUp ? '🟢' : '🔴';
    const ram = m.ramMb ? ` | <code>${m.ramMb}MB</code>` : '';
    const ping = m.latencyMs ? ` | <code>${m.latencyMs}ms</code>` : '';
    const state = m.activeOp
      ? `<i>${escapeHtml(m.activeOp.toUpperCase())}...</i>`
      : m.isUp
        ? `<b>ONLINE</b> (PID <code>${m.pid || '-'}</code>${ram}${ping})\n   👉 /info_${m.key} | /restart_${m.key} | /log_${m.key}`
        : `<b>OFFLINE</b>\n   👉 /start_${m.key} | /err_${m.key} | /info_${m.key}`;
    return `${icon} <b>:${m.port}</b> <code>${m.key}</code> — ${escapeHtml(m.shortName || m.title)}: ${state}`;
  });

  return (
    `📊 <b>TRẠNG THÁI SERVER PRODUCTION (192.168.14.10)</b>\n` +
    `🟢 <b>${upCount}/${mods.length} Services ONLINE</b> | 🧠 Tổng RAM JVM: <code>${totalRam.toFixed(0)} MB</code>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    lines.join('\n') +
    `\n━━━━━━━━━━━━━━━━━━━━\n` +
    (stoppedCount > 0
      ? `⚠️ Có <b>${stoppedCount}</b> service đang dừng 👉 Chạm /start_all để bật lại!\n`
      : `✅ Tất cả ${mods.length} services trên Server 192.168.14.10 đang hoạt động bình thường.\n`) +
    `💡 Chạm /help • /server • /events để xem thêm.`
  );
}

function buildHelpMessage(statusData) {
  const mods = (statusData.modules || []).filter((m) => !m.isLibrary);
  const keysList = mods
    .map((m) => {
      const icon = m.isUp ? '🟢' : '🔴';
      const actionCmd = m.isUp ? `/restart_${m.key} | /stop_${m.key}` : `/start_${m.key}`;
      return (
        `${icon} <b>:${m.port}</b> <code>${m.key}</code> — ${escapeHtml(m.title)}\n` +
        `   👉 /info_${m.key} | ${actionCmd} | /log_${m.key} | /err_${m.key}`
      );
    })
    .join('\n');

  return (
    `🤖 <b>TRAXECO SERVICE MANAGER BOT (@TraxEco_Bot)</b>\n` +
    `🖥 <b>Server đang kết nối:</b> <code>192.168.14.10:8099</code>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    `📌 <b>1. Giám sát & Kiểm tra Hệ thống:</b>\n` +
    `• <code>/status</code> — Bảng trạng thái 🟢/🔴, PID, RAM toàn bộ ${mods.length} services\n` +
    `• <code>/server</code> — Thông số máy chủ vật lý 192.168.14.10 (CPU, RAM Host, JDK)\n` +
    `• <code>/events</code> — Xem 10 lịch sử sự kiện / thao tác mới nhất trên Server\n` +
    `• <code>/info/fgs</code> (hoặc chạm /info_fgs) — Xem chi tiết sâu 1 service\n` +
    `• <code>/help</code> — Hiển thị bảng đầy đủ các tính năng này\n\n` +
    `⚡ <b>2. Điều khiển từng Service độc lập:</b>\n` +
    `• <code>/restart/&lt;key&gt;</code> (hoặc chạm /restart_fgs) — Restart riêng 1 service\n` +
    `• <code>/start/&lt;key&gt;</code> (hoặc chạm /start_fgs) — Bật riêng 1 service\n` +
    `• <code>/stop/&lt;key&gt;</code> (hoặc chạm /stop_fgs) — Dừng riêng 1 service\n\n` +
    `🚀 <b>3. Điều khiển Hàng loạt (Bulk Actions):</b>\n` +
    `• <code>/start/all</code> (hoặc chạm /start_all) — <b>Chỉ bật các service đang dừng</b>\n` +
    `• <code>/restart/all</code> (hoặc chạm /restart_all) — Restart toàn bộ các service\n` +
    `• <code>/stop/all</code> (hoặc chạm /stop_all) — Dừng toàn bộ các service\n\n` +
    `📜 <b>4. Tra cứu & Xóa Log trực tiếp trên Telegram:</b>\n` +
    `• <code>/log/&lt;key&gt;</code> (hoặc chạm /log_fgs) — Xem 25 dòng log mới nhất\n` +
    `• <code>/err/&lt;key&gt;</code> (hoặc chạm /err_fgs) — Xem riêng log lỗi (Stderr / Exception)\n` +
    `• <code>/clearlog/&lt;key&gt;</code> (hoặc chạm /clearlog_fgs) — Xóa sạch log cũ\n\n` +
    `🗂 <b>5. Danh sách ${mods.length} Services trên Server 192.168.14.10:</b>\n` +
    keysList
  );
}

function buildServerMessage(statusData) {
  const h = statusData.host || {};
  const mods = (statusData.modules || []).filter((m) => !m.isLibrary);
  const upCount = mods.filter((m) => m.isUp).length;
  const totalJvmRam = mods.reduce((sum, m) => sum + (Number(m.ramMb) || 0), 0);
  const usedHostGb = ((Number(h.totalMemGb) || 0) - (Number(h.freeMemGb) || 0)).toFixed(1);

  return (
    `🖥 <b>THÔNG SỐ MÁY CHỦ PRODUCTION (192.168.14.10)</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    `• <b>Địa chỉ Monitor:</b> <code>http://192.168.14.10:8099</code>\n` +
    `• <b>CPU Threads:</b> <code>${h.cpus || '-'} vCores</code>\n` +
    `• <b>RAM Máy Chủ (Đang dùng / Tổng):</b> <code>${usedHostGb} GB / ${h.totalMemGb || '-'} GB</code> (Trống <code>${h.freeMemGb || '-'} GB</code>)\n` +
    `• <b>Tổng RAM ${upCount} JVM Services:</b> <code>${totalJvmRam.toFixed(1)} MB</code>\n` +
    `• <b>Java Runtime:</b> <code>${escapeHtml(h.javaHome || '-')}</code>\n` +
    `• <b>Services đang chạy:</b> <b>${upCount}/${mods.length} ONLINE</b>`
  );
}

function buildEventsMessage(statusData) {
  const events = (statusData.events || []).slice(0, 10);
  if (events.length === 0) {
    return `⚡ <b>LỊCH SỬ SỰ KIỆN (192.168.14.10)</b>\nChưa có sự kiện nào được ghi nhận.`;
  }
  const lines = events.map((ev) => {
    const t = new Date(ev.timestamp).toLocaleTimeString('vi-VN', { hour12: false });
    const icon = ev.type === 'error' ? '🔴' : ev.type === 'warn' ? '🟡' : ev.type === 'success' ? '🟢' : '🔵';
    return `${icon} <code>[${t}]</code> <b>[${escapeHtml(String(ev.key || 'SYS').toUpperCase())}]</b> ${escapeHtml(ev.message)}`;
  });
  return (
    `⚡ <b>10 SỰ KIỆN MỚI NHẤT TRÊN SERVER 192.168.14.10</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    lines.join('\n')
  );
}

function buildServiceInfoMessage(mod) {
  const routes = Array.isArray(mod.routes) && mod.routes.length > 0 ? mod.routes.join(', ') : '(Chạy độc lập trực tiếp trên Port riêng)';
  return (
    `🔍 <b>CHI TIẾT SERVICE: ${escapeHtml(mod.title)} (192.168.14.10)</b>\n` +
    `━━━━━━━━━━━━━━━━━━━━\n` +
    `• <b>Mã (Key):</b> <code>${mod.key}</code> | <b>Module:</b> <code>${escapeHtml(mod.module)}</code>\n` +
    `• <b>Trạng thái:</b> <b>${mod.isUp ? '🟢 ONLINE' : '🔴 OFFLINE'}</b>\n` +
    `• <b>Port:</b> <code>:${mod.port}</code> | <b>PID:</b> <code>${mod.pid || '-'}</code> | <b>Ping:</b> <code>${mod.latencyMs ? mod.latencyMs + 'ms' : '-'}</code>\n` +
    `• <b>RAM đang dùng:</b> <code>${mod.ramMb ? mod.ramMb + ' MB' : '-'}</code> (Max <code>-Xmx${mod.xmx || '512m'}</code>)\n` +
    `• <b>Windows Service:</b> <code>${escapeHtml(mod.serviceName || '-')}</code>\n` +
    `• <b>File .JAR:</b> <code>${escapeHtml(mod.jarName)}</code> (${mod.jarExists ? mod.jarSizeMb + ' MB' : 'Chưa có file'})\n` +
    `• <b>API Routes:</b> <code>${escapeHtml(routes)}</code>\n\n` +
    `👉 <b>Lệnh thao tác nhanh:</b>\n` +
    `• /restart_${mod.key} | /start_${mod.key} | /stop_${mod.key}\n` +
    `• /log_${mod.key} | /err_${mod.key} | /clearlog_${mod.key}`
  );
}

async function waitForModuleActionCompletion(key, action, oldPid, fromChatId) {
  activeTelegramOps.add(key);
  try {
    const startMs = Date.now();
    await new Promise((r) => setTimeout(r, 1500));
    let finalMod = null;
    while (Date.now() - startMs < 95000) {
      const st = await fetchServerJson('/api/status');
      const m = (st.modules || []).find((x) => x.key.toLowerCase() === key.toLowerCase());
      if (!m) break;
      finalMod = m;
      if (!m.activeOp) {
        break;
      }
      await new Promise((r) => setTimeout(r, 1500));
    }

    if (!finalMod) return;

    if (action === 'stop') {
      if (!finalMod.isUp) {
        await sendTelegramMessage(
          `⏹ <b>ĐÃ DỪNG SERVICE THÀNH CÔNG! (192.168.14.10)</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Service:</b> ${escapeHtml(finalMod.title)} (<code>${finalMod.key}</code>)\n` +
          `• <b>Port:</b> <code>:${finalMod.port}</code> — 🔴 <b>OFFLINE</b>\n` +
          `👉 Bật lại bất cứ lúc nào: <code>/start/${finalMod.key}</code> (/start_${finalMod.key})`,
          fromChatId
        );
      } else {
        await sendTelegramMessage(
          `❌ <b>KHÔNG THỂ DỪNG SERVICE ${escapeHtml(finalMod.title)} (:${finalMod.port})!</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Trạng thái hiện tại:</b> Vẫn đang 🟢 ONLINE (PID <code>${finalMod.pid}</code>)\n` +
          `• <b>Nguyên nhân:</b> Tiến trình <code>PID ${finalMod.pid}</code> đang chạy dưới quyền Administrator / Windows Service cao hơn tiến trình Monitor hiện tại.\n` +
          `👉 <b>Cách khắc phục:</b> Copy file <code>traxeco-monitor-v2.jar</code> và <code>1-Start-Service-Manager.bat</code> mới lên Server rồi chạy (sẽ tự động xin quyền Administrator để tắt mọi PID!).`,
          fromChatId
        );
      }
    } else if (action === 'start' || action === 'restart') {
      if (finalMod.isUp) {
        const elapsed = ((Date.now() - startMs) / 1000).toFixed(1);
        const samePidWarn = (action === 'restart' && oldPid && finalMod.pid === oldPid)
          ? `\n⚠️ <i>Lưu ý: PID (${oldPid}) không đổi — có thể tiến trình cũ đang chạy bằng quyền Administrator nên không cho phép tắt để khởi tạo PID mới.</i>`
          : '';
        await sendTelegramMessage(
          `✅ <b>${action.toUpperCase()} SERVICE THÀNH CÔNG! (192.168.14.10)</b>\n` +
          `━━━━━━━━━━━━━━━━━━━━\n` +
          `• <b>Service:</b> ${escapeHtml(finalMod.title)} (<code>${finalMod.key}</code>)\n` +
          `• <b>Port:</b> <code>:${finalMod.port}</code> — 🟢 <b>ONLINE</b> (sau <code>${elapsed}s</code>)\n` +
          `• <b>PID:</b> <code>${finalMod.pid || '-'}</code> | <b>RAM:</b> <code>${finalMod.ramMb || 0} MB</code>` +
          samePidWarn +
          `\n👉 Xem chi tiết: /info_${finalMod.key} | Xem log: /log_${finalMod.key}`,
          fromChatId
        );
      } else {
        await sendTelegramMessage(
          `❌ <b>${action.toUpperCase()} SERVICE THẤT BẠI! (192.168.14.10)</b>\n` +
          `• <b>Service:</b> ${escapeHtml(finalMod.title)} (<code>:${finalMod.port}</code>) hiện vẫn 🔴 OFFLINE.\n` +
          `👉 Bấm /err_${finalMod.key} hoặc /log_${finalMod.key} để xem chi tiết lỗi!`,
          fromChatId
        );
      }
    }
  } finally {
    setTimeout(() => activeTelegramOps.delete(key), 3000);
  }
}

async function checkRemoteWebEvents(statusData) {
  if (!statusData || !Array.isArray(statusData.events)) return;
  // If remote server is already running monitorVersion >= 2, it pushes its own Web UI notifications
  if (Number(statusData.monitorVersion) >= 2) return;

  const events = statusData.events;
  if (!initializedEvents) {
    for (const ev of events) {
      seenEventKeys.add(`${ev.timestamp}|${ev.key}|${ev.message}`);
    }
    initializedEvents = true;
    return;
  }

  const newEvents = [];
  for (const ev of events) {
    const k = `${ev.timestamp}|${ev.key}|${ev.message}`;
    if (!seenEventKeys.has(k)) {
      seenEventKeys.add(k);
      newEvents.unshift(ev);
    }
  }

  for (const ev of newEvents) {
    if (activeTelegramOps.has(ev.key)) continue;
    const msg = String(ev.message || '');
    if (msg.includes('Starting ') || msg.includes('Stopping ') || msg.includes('Restarting ONLY ')) continue;
    if (msg.includes('Đã gửi tin nhắn Test')) continue;

    const mod = (statusData.modules || []).find((m) => m.key === ev.key);
    if (msg.startsWith('Stopped ') && mod && mod.isUp) {
      await sendTelegramMessage(
        `⚠️ <b>[WEB MONITOR 192.168.14.10] CẢNH BÁO DỪNG SERVICE KHÔNG THÀNH CÔNG</b>\n` +
        `━━━━━━━━━━━━━━━━━━━━\n` +
        `• <b>Service:</b> ${escapeHtml(mod.title)} (<code>:${mod.port}</code>)\n` +
        `• <b>Hiện trạng:</b> Tiến trình <code>PID ${mod.pid}</code> vẫn đang 🟢 <b>ONLINE</b>!\n` +
        `• <b>Nguyên nhân:</b> Tiến trình trên Port <code>:${mod.port}</code> đang chạy bằng quyền Administrator/Windows Service cao hơn.\n` +
        `👉 Hãy cập nhật <code>traxeco-monitor-v2.jar</code> & chạy <code>1-Start-Service-Manager.bat</code> (tự động xin quyền Admin)!`
      );
      continue;
    }

    const icon = ev.type === 'error' ? '❌' : ev.type === 'warn' ? '🗑' : ev.type === 'success' ? '✅' : '🔔';
    await sendTelegramMessage(
      `${icon} <b>[WEB MONITOR 192.168.14.10] THÔNG BÁO THAO TÁC</b>\n` +
      `━━━━━━━━━━━━━━━━━━━━\n` +
      `• <b>Đối tượng:</b> <code>${escapeHtml(String(ev.key || 'system').toUpperCase())}</code>\n` +
      `• <b>Chi tiết:</b> ${escapeHtml(msg)}`
    );
  }
}

async function handleTelegramCommand(rawText, fromChatId) {
  const clean = String(rawText || '').trim().replace(/@\w+/g, '');
  if (!clean.startsWith('/')) return;

  let cmd = '';
  let targetKey = '';

  const slashMatch = clean.match(/^\/([a-zA-Z]+)\/([a-zA-Z0-9_-]+)$/);
  const underMatch = clean.match(/^\/([a-zA-Z]+)_([a-zA-Z0-9_-]+)$/);
  const spaceMatch = clean.match(/^\/([a-zA-Z]+)(?:\s+([a-zA-Z0-9_-]+))?$/);

  if (slashMatch) {
    cmd = slashMatch[1].toLowerCase();
    targetKey = slashMatch[2].toLowerCase();
  } else if (underMatch) {
    cmd = underMatch[1].toLowerCase();
    targetKey = underMatch[2].toLowerCase();
  } else if (spaceMatch) {
    cmd = spaceMatch[1].toLowerCase();
    targetKey = (spaceMatch[2] || '').toLowerCase();
  } else {
    cmd = clean.slice(1).toLowerCase();
  }

  const statusData = await fetchServerJson('/api/status');
  const mods = (statusData.modules || []).filter((m) => !m.isLibrary);

  if (cmd === 'help' || cmd === 'menu' || (cmd === 'start' && !targetKey)) {
    const kb = [
      [
        { text: '📊 Trạng Thái (/status)', callback_data: '/status' },
        { text: '🖥 Máy Chủ (/server)', callback_data: '/server' }
      ],
      [
        { text: '⚡ Sự Kiện (/events)', callback_data: '/events' },
        { text: '🟢 Bật Các App Dừng (/start/all)', callback_data: '/start/all' }
      ]
    ];
    await sendTelegramMessage(buildHelpMessage(statusData), fromChatId, kb);
    return;
  }

  if (cmd === 'status' || cmd === 'list' || cmd === 'ping') {
    const kb = [
      [
        { text: '🔄 Làm mới Status', callback_data: '/status' },
        { text: '🟢 Start Các App Dừng', callback_data: '/start/all' },
        { text: '📖 Bảng Lệnh /help', callback_data: '/help' }
      ]
    ];
    await sendTelegramMessage(buildStatusMessage(statusData), fromChatId, kb);
    return;
  }

  if (cmd === 'server' || cmd === 'host' || cmd === 'ram') {
    await sendTelegramMessage(buildServerMessage(statusData), fromChatId);
    return;
  }

  if (cmd === 'events' || cmd === 'history') {
    await sendTelegramMessage(buildEventsMessage(statusData), fromChatId);
    return;
  }

  if (cmd === 'info' || cmd === 'detail') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng nhập kèm mã service! Ví dụ: <code>/info/fgs</code> (hoặc chạm /info_fgs)`, fromChatId);
      return;
    }
    const mod = mods.find((m) => m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code> trên Server 192.168.14.10. Gõ <code>/help</code> để xem danh sách!`, fromChatId);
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
    await sendTelegramMessage(buildServiceInfoMessage(mod), fromChatId, kb);
    return;
  }

  if (cmd === 'clearlog' || cmd === 'clearlogs') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng chỉ định mã service! Ví dụ: <code>/clearlog/fgs</code>`, fromChatId);
      return;
    }
    const mod = mods.find((m) => m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code>!`, fromChatId);
      return;
    }
    await fetchServerJson(`/api/logs/clear?key=${encodeURIComponent(mod.key)}`, { method: 'POST' });
    await sendTelegramMessage(`🧹 Đã xóa sạch log của <b>${escapeHtml(mod.title)}</b> (<code>:${mod.port}</code>) trên Server 192.168.14.10!`, fromChatId);
    return;
  }

  if (cmd === 'log' || cmd === 'logs' || cmd === 'err' || cmd === 'error') {
    if (!targetKey) {
      await sendTelegramMessage(`⚠️ Vui lòng chỉ định mã service! Ví dụ: <code>/log/fgs</code> hoặc bấm /log_fgs`, fromChatId);
      return;
    }
    const mod = mods.find((m) => m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code>! Gõ <code>/help</code> để xem danh sách mã.`, fromChatId);
      return;
    }
    const isErrOnly = cmd === 'err' || cmd === 'error';
    const logData = await fetchServerJson(`/api/logs?key=${encodeURIComponent(mod.key)}`);
    const lines = isErrOnly
      ? (logData.errLogs || []).slice(-25)
      : [...(logData.errLogs || []).slice(-10), ...(logData.outLogs || []).slice(-20)];
    const filtered = lines.filter((l) => l && String(l).trim().length > 0).slice(-25);
    const body = filtered.length > 0 ? escapeHtml(filtered.join('\n')).slice(-3200) : '(Chưa có dữ liệu log)';
    const msg =
      `📜 <b>${isErrOnly ? 'ERROR LOG' : 'LIVE LOG'}: ${escapeHtml(mod.title)} (:${mod.port}) [192.168.14.10]</b>\n` +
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
      await sendTelegramMessage(`⏳ Đang gửi lệnh <b>${bulkAct.toUpperCase()}</b> tới Server <code>192.168.14.10:8099</code>...`, fromChatId);
      await fetchServerJson('/api/action', {
        method: 'POST',
        body: JSON.stringify({ key: 'all', action: bulkAct })
      });
      return;
    }
    const mod = mods.find((m) => m.key.toLowerCase() === targetKey);
    if (!mod) {
      await sendTelegramMessage(`❌ Không tìm thấy service <code>${escapeHtml(targetKey)}</code> trên Server 192.168.14.10!`, fromChatId);
      return;
    }
    const oldPid = mod.pid;
    await sendTelegramMessage(
      `⏳ Đang thực hiện lệnh <b>${cmd.toUpperCase()}</b> cho <b>${escapeHtml(mod.title)}</b> (Port <code>:${mod.port}</code>) trên Server <code>192.168.14.10</code>...`,
      fromChatId
    );
    await fetchServerJson('/api/action', {
      method: 'POST',
      body: JSON.stringify({ key: mod.key, action: cmd })
    });
    waitForModuleActionCompletion(mod.key, cmd, oldPid, fromChatId).catch(() => {});
    return;
  }

  await sendTelegramMessage(`❓ Lệnh không hợp lệ: <code>${escapeHtml(clean)}</code>\n👉 Gõ <code>/help</code> để xem danh sách lệnh hỗ trợ!`, fromChatId);
}

async function pollLoop() {
  console.log(`[Telegram Bridge] Bridging @TraxEco_Bot <-> Production Server ${SERVER_URL}`);
  while (true) {
    try {
      let remoteBotConnected = false;
      try {
        const st = await fetchServerJson('/api/status');
        remoteBotConnected = Boolean(st?.telegram?.botConnected);
        await checkRemoteWebEvents(st);
      } catch {}

      if (!remoteBotConnected) {
        const res = await fetch(`https://api.telegram.org/bot${BOT_TOKEN}/getUpdates?offset=${lastUpdateId}&timeout=6`);
        if (res.ok) {
          const data = await res.json();
          if (data.ok && Array.isArray(data.result)) {
            for (const upd of data.result) {
              lastUpdateId = upd.update_id + 1;
              const msg = upd.message || upd.edited_message || upd.channel_post;
              const cb = upd.callback_query;
              if (cb && cb.data) {
                const fromChat = String(cb.message?.chat?.id || activeChatId);
                try {
                  await fetch(`https://api.telegram.org/bot${BOT_TOKEN}/answerCallbackQuery`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ callback_query_id: cb.id, text: `Đang thực thi: ${cb.data}` })
                  });
                } catch {}
                handleTelegramCommand(cb.data, fromChat).catch((err) => console.error(err));
              } else if (msg && msg.text) {
                const fromChat = String(msg.chat?.id || activeChatId);
                activeChatId = fromChat;
                if (msg.text.trim().startsWith('/')) {
                  handleTelegramCommand(msg.text.trim(), fromChat).catch((err) => console.error(err));
                }
              }
            }
          }
        }
      }
    } catch {}
    await new Promise((r) => setTimeout(r, 1500));
  }
}

pollLoop();
