const state = {
  user: null,
  departments: [],
  sessions: [],
  currentSession: null,
  quota: null,
  file: null,
  docs: [],
  visibleDocs: [],
  adminDocs: [],
  qaRecords: [],
  busy: false
};

const viewMeta = {
  chat: ['智能问答', '基于课程资料的检索增强问答（RAG）'],
  docs: ['我的文档', '上传课程资料，系统自动完成解析、切分与向量入库'],
  kbs: ['我的知识库', '创建个人/课程共享知识库，管理成员与文档'],
  profile: ['个人中心', '修改个人资料与密码'],
  overview: ['数据看板', '知识库运营数据与高频问题洞察'],
  'admin-docs': ['知识库管理', '管理全系统文档、解析状态与版本'],
  'admin-users': ['用户管理', '管理系统账号、启停与重置密码'],
  'admin-qa': ['问答记录', '查看全局问答留痕，支持筛选与导出']
};

const welcomeHtml = document.getElementById('chatWelcome').outerHTML;

document.addEventListener('DOMContentLoaded', init);

async function init() {
  bindEvents();
  try {
    state.user = await api('/api/auth/me');
  } catch (error) {
    return;
  }
  renderUser();
  try {
    await Promise.all([loadDepartments(), loadQuota()]);
  } catch (error) {
    toast(error.message, true);
  }
  switchView('chat');
}

function bindEvents() {
  document.querySelectorAll('.nav-item').forEach((button) => {
    button.addEventListener('click', () => switchView(button.dataset.view));
  });

  document.getElementById('logoutBtn').addEventListener('click', async () => {
    try {
      await api('/api/auth/logout', { method: 'POST' });
    } finally {
      location.href = '/login.html';
    }
  });

  document.getElementById('newChatBtn').addEventListener('click', newChat);
  document.getElementById('askForm').addEventListener('submit', (event) => {
    event.preventDefault();
    sendQuestion();
  });
  document.getElementById('questionInput').addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      sendQuestion();
    }
  });
  document.getElementById('questionInput').addEventListener('input', autoResize);

  document.getElementById('chatMessages').addEventListener('click', (event) => {
    const suggestion = event.target.closest('.suggestions button');
    if (suggestion) {
      sendQuestion(suggestion.textContent.trim());
      return;
    }
    const source = event.target.closest('.source-row');
    if (source) {
      source.classList.toggle('open');
    }
  });

  document.getElementById('dropzone').addEventListener('click', () => {
    document.getElementById('fileInput').click();
  });
  document.getElementById('fileInput').addEventListener('change', (event) => {
    selectFile(event.target.files[0]);
  });
  const dropzone = document.getElementById('dropzone');
  ['dragenter', 'dragover'].forEach((type) => {
    dropzone.addEventListener(type, (event) => {
      event.preventDefault();
      dropzone.classList.add('dragover');
    });
  });
  ['dragleave', 'drop'].forEach((type) => {
    dropzone.addEventListener(type, (event) => {
      event.preventDefault();
      dropzone.classList.remove('dragover');
    });
  });
  dropzone.addEventListener('drop', (event) => {
    if (event.dataTransfer.files.length) {
      selectFile(event.dataTransfer.files[0]);
    }
  });
  document.getElementById('uploadBtn').addEventListener('click', () => uploadDocument(false));

  document.getElementById('myDocs').addEventListener('click', async (event) => {
    const button = event.target.closest('[data-version-id]');
    if (button) {
      await showVersions(button.dataset.versionId);
    }
  });

  document.getElementById('adminDocSearch').addEventListener('click', loadAdminDocs);
  document.getElementById('adminDocKeyword').addEventListener('keydown', (event) => {
    if (event.key === 'Enter') loadAdminDocs();
  });
  document.getElementById('adminDocBody').addEventListener('click', async (event) => {
    const versionButton = event.target.closest('[data-version-id]');
    if (versionButton) {
      await showVersions(versionButton.dataset.versionId);
      return;
    }
    const toggleButton = event.target.closest('[data-toggle-id]');
    if (toggleButton) {
      await toggleDocument(toggleButton.dataset.toggleId, toggleButton.dataset.enabled === 'true');
    }
  });
  document.getElementById('reindexBtn').addEventListener('click', reindexAll);

  document.getElementById('adminQaSearch').addEventListener('click', loadAdminQa);
  document.getElementById('adminQaKeyword').addEventListener('keydown', (event) => {
    if (event.key === 'Enter') loadAdminQa();
  });
  document.getElementById('adminQaExport').addEventListener('click', () => {
    const keyword = document.getElementById('adminQaKeyword').value.trim();
    window.location.href = '/api/admin/qa-records/export?keyword=' + encodeURIComponent(keyword);
  });
  document.getElementById('adminQaBody').addEventListener('click', (event) => {
    const button = event.target.closest('[data-qa-id]');
    if (button) {
      const record = state.qaRecords.find((item) => String(item.id) === button.dataset.qaId);
      if (record) {
        showQaDetail(record);
      }
    }
  });

  // 个人中心
  document.getElementById('saveProfileBtn').addEventListener('click', saveProfile);
  document.getElementById('changePwdBtn').addEventListener('click', changePassword);

  // 管理员用户管理
  document.getElementById('adminUserSearch').addEventListener('click', loadAdminUsers);
  document.getElementById('adminUserKeyword').addEventListener('keydown', (event) => {
    if (event.key === 'Enter') loadAdminUsers();
  });
  document.getElementById('adminUserBody').addEventListener('click', async (event) => {
    const toggle = event.target.closest('[data-user-toggle]');
    if (toggle) {
      const id = toggle.dataset.userToggle;
      const enabled = toggle.dataset.enabled === 'true';
      await toggleUserStatus(id, enabled ? 0 : 1);
      return;
    }
    const reset = event.target.closest('[data-user-reset]');
    if (reset) {
      await resetUserPassword(reset.dataset.userReset);
      return;
    }
    const del = event.target.closest('[data-user-delete]');
    if (del) {
      await deleteUser(del.dataset.userDelete);
    }
  });

  document.getElementById('modalClose').addEventListener('click', closeModal);
  document.getElementById('modal').addEventListener('click', (event) => {
    if (event.target.id === 'modal') closeModal();
  });
  document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape') closeModal();
  });
}

/* ==================== 通用 ==================== */
async function api(url, options = {}) {
  const response = await fetch(url, { credentials: 'same-origin', ...options });
  let payload = null;
  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    payload = await response.json().catch(() => null);
  }
  if (response.status === 401) {
    location.href = '/login.html';
    throw new Error('登录已失效');
  }
  if (!response.ok || (payload && payload.success === false)) {
    const error = new Error((payload && payload.message) || '请求失败，请稍后重试');
    error.status = response.status;
    throw error;
  }
  return payload ? payload.data : null;
}

/**
 * 显示"查看原文"模态窗口。
 * @param {{content: string, pageIndex: number, heading: string, sliceType: string, chunkIndex: number}} data
 */
/**
 * 打开 PDF iframe 预览弹窗，自动跳转到指定页。
 * 浏览器内置 PDF viewer 支持 URL 锚点 #page=N。
 * @param {string|number} docId
 * @param {number} page  1-based 页码
 */
function openPdfViewer(docId, page) {
  const url = `/api/documents/${docId}/file#page=${page || 1}`;
  const overlay = document.createElement('div');
  overlay.className = 'modal-overlay';
  overlay.innerHTML = `
    <div class="modal modal-pdf">
      <div class="modal-header">
        <h3>📖 原文预览 <span class="pill pill-page">第 ${page || 1} 页</span></h3>
        <div style="display:flex;gap:8px;align-items:center;">
          <button class="page-nav page-prev" title="上一页">◀</button>
          <button class="page-nav page-next" title="下一页">▶</button>
          <button class="modal-close" title="关闭">×</button>
        </div>
      </div>
      <div class="modal-body modal-body-pdf">
        <iframe id="pdf-frame" src="${url}" width="100%" height="100%" frameborder="0"></iframe>
      </div>
    </div>
  `;
  document.body.appendChild(overlay);

  // 页码导航（改 iframe src 的锚点即可）
  let currentPage = page || 1;
  const frame = overlay.querySelector('#pdf-frame');
  const reload = () => { frame.src = `/api/documents/${docId}/file#page=${currentPage}`; };
  overlay.querySelector('.page-prev').onclick = () => { if (currentPage > 1) { currentPage--; reload(); } };
  overlay.querySelector('.page-next').onclick = () => { currentPage++; reload(); };

  const close = () => overlay.remove();
  overlay.addEventListener('click', (ev) => {
    if (ev.target === overlay || ev.target.classList.contains('modal-close')) close();
  });
  document.addEventListener('keydown', (ev) => { if (ev.key === 'Escape') close(); }, { once: true });
}

function showSourceModal(data) {
  const overlay = document.createElement('div');
  overlay.className = 'modal-overlay';
  overlay.innerHTML = `
    <div class="modal">
      <div class="modal-header">
        <h3>📄 片段原文</h3>
        <button class="modal-close" title="关闭">×</button>
      </div>
      <div class="modal-meta">
        ${data.pageIndex > 0 ? `<span class="pill">第 ${data.pageIndex} 页</span>` : ''}
        ${data.heading ? `<span class="pill">${escapeHtml(data.heading)}</span>` : ''}
        <span class="pill pill-type">${escapeHtml(data.sliceType || 'PARAGRAPH')}</span>
        <span class="pill pill-chunk">片段 #${data.chunkIndex}</span>
      </div>
      <div class="modal-body ${data.sliceType === 'CODE_BLOCK' ? 'is-code' : ''} ${data.sliceType === 'TABLE' ? 'is-table' : ''}">
        <pre>${escapeHtml(data.content)}</pre>
      </div>
    </div>
  `;
  document.body.appendChild(overlay);

  const close = () => overlay.remove();
  overlay.addEventListener('click', (ev) => {
    if (ev.target === overlay || ev.target.classList.contains('modal-close')) close();
  });
  document.addEventListener('keydown', (ev) => { if (ev.key === 'Escape') close(); }, { once: true });
}

function escapeHtml(value) {
  return String(value === null || value === undefined ? '' : value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatAnswer(text) {
  let html = escapeHtml(text || '');
  html = html.replace(/\*\*(.+?)\*\*/g, '<b>$1</b>');
  html = html.replace(/\[(\d{1,2})\]/g, '<span class="cite">$1</span>');
  return html.replace(/\n/g, '<br>');
}

function formatTime(value) {
  if (!value) return '-';
  return String(value).replace('T', ' ').slice(0, 16);
}

function formatSize(bytes) {
  if (!bytes && bytes !== 0) return '-';
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
  return (bytes / 1024 / 1024).toFixed(2) + ' MB';
}

function badge(text, tone) {
  return `<span class="badge ${tone || ''}">${escapeHtml(text)}</span>`;
}

function docStatusBadge(status) {
  if (status === 'ENABLED') return badge('已启用', 'ok');
  if (status === 'DISABLED') return badge('已停用', 'gray');
  return badge('历史版本', 'gray');
}

function parseStatusBadge(status) {
  if (status === 'PARSED') return badge('已解析', 'ok');
  if (status === 'FAILED') return badge('解析失败', 'danger');
  if (status === 'PROCESSING') return badge('处理中', 'warn');
  return badge('待处理', 'gray');
}

function toast(message, isError = false) {
  const element = document.getElementById('toast');
  element.textContent = message;
  element.classList.toggle('error', isError);
  element.classList.remove('hidden');
  clearTimeout(element._timer);
  element._timer = setTimeout(() => element.classList.add('hidden'), 3600);
}

function openModal(title, html) {
  document.getElementById('modalTitle').textContent = title;
  document.getElementById('modalBody').innerHTML = html;
  document.getElementById('modal').classList.remove('hidden');
}

function closeModal() {
  document.getElementById('modal').classList.add('hidden');
}

function autoResize() {
  const input = document.getElementById('questionInput');
  input.style.height = 'auto';
  input.style.height = Math.min(input.scrollHeight, 130) + 'px';
}

/* ==================== 用户与导航 ==================== */
function renderUser() {
  const user = state.user;
  const isAdmin = user.role === 'ADMIN';
  document.getElementById('sideName').textContent = user.name;
  document.getElementById('sideAvatar').textContent = user.name.slice(0, 1);
  document.getElementById('topUser').textContent = user.name + ' · ' + user.loginId;
  document.querySelectorAll('.admin-only').forEach((element) => {
    element.classList.toggle('hidden', !isAdmin);
  });
  updateRoleLabel();
}

function updateRoleLabel() {
  const user = state.user;
  if (!user) return;
  if (user.role === 'ADMIN') {
    document.getElementById('sideRole').textContent = '部门管理员';
    return;
  }
  const department = state.departments.find((item) => item.id === user.departmentId);
  document.getElementById('sideRole').textContent = (department ? department.name : '未分配部门') + ' · 员工';
}

function switchView(view) {
  document.querySelectorAll('.nav-item').forEach((button) => {
    button.classList.toggle('active', button.dataset.view === view);
  });
  document.querySelectorAll('.view').forEach((section) => {
    section.classList.toggle('hidden', section.id !== 'view-' + view);
  });
  const meta = viewMeta[view] || ['', ''];
  document.getElementById('pageTitle').textContent = meta[0];
  document.getElementById('pageSub').textContent = meta[1];

  if (view === 'chat') {
    loadSessions();
  } else if (view === 'docs') {
    loadMyDocs();
    loadVisibleDocs();
    loadKbOptions();
  } else if (view === 'kbs') {
    loadKbs();
  } else if (view === 'profile') {
    loadProfile();
  } else if (view === 'overview') {
    loadOverview();
  } else if (view === 'admin-docs') {
    loadAdminDocs();
  } else if (view === 'admin-users') {
    loadAdminUsers();
  } else if (view === 'admin-qa') {
    loadAdminQa();
  }
}

async function loadDepartments() {
  state.departments = await api('/api/departments');
  const adminDocDept = document.getElementById('adminDocDept');
  const docDept = document.getElementById('docDept');
  const options = state.departments
    .map((item) => `<option value="${item.id}">${escapeHtml(item.name)}</option>`)
    .join('');
  adminDocDept.innerHTML = '<option value="">全部部门</option>' + options;
  docDept.innerHTML = options;
  if (state.user && state.user.departmentId !== undefined) {
    docDept.value = String(state.user.departmentId);
  }
  updateRoleLabel();
}

async function loadQuota() {
  const quota = await api('/api/chat/quota');
  state.quota = quota;
  const pill = document.getElementById('quotaPill');
  if (quota.unlimited) {
    pill.textContent = `今日提问 ${quota.used} 次 · 不限次数`;
  } else {
    pill.textContent = `今日剩余 ${quota.remaining} 次`;
    pill.style.background = quota.remaining <= 5 ? '#fff3e6' : '#e9f9f4';
    pill.style.color = quota.remaining <= 5 ? '#b26205' : '#0d8a6c';
  }
}

/* ==================== 问答 ==================== */
async function loadSessions() {
  try {
    state.sessions = await api('/api/chat/sessions');
    renderSessions();
  } catch (error) {
    toast(error.message, true);
  }
}

function renderSessions() {
  const container = document.getElementById('sessionList');
  if (!state.sessions.length) {
    container.innerHTML = '<div class="empty" style="padding:24px 12px;">暂无会话，开始你的第一次提问吧</div>';
    return;
  }
  container.innerHTML = state.sessions.map((session) => `
    <button class="session-item ${session.id === state.currentSession ? 'active' : ''}" data-session-id="${session.id}">
      <b>${escapeHtml(session.title || '未命名会话')}</b>
      <span>${session.questionCount} 个问题 · ${formatTime(session.updatedAt)}</span>
    </button>
  `).join('');
  container.querySelectorAll('.session-item').forEach((button) => {
    button.addEventListener('click', () => openSession(button.dataset.sessionId));
  });
}

async function openSession(sessionId) {
  state.currentSession = sessionId;
  renderSessions();
  try {
    const messages = await api(`/api/chat/sessions/${sessionId}/messages`);
    const container = document.getElementById('chatMessages');
    if (!messages.length) {
      resetChat();
      return;
    }
    container.innerHTML = '';
    messages.forEach((message) => appendMessage(message.role, message.content,
      message.sources, message.createdAt, null));
    scrollToBottom();
  } catch (error) {
    toast(error.message, true);
  }
}

function newChat() {
  state.currentSession = null;
  renderSessions();
  resetChat();
}

function resetChat() {
  const container = document.getElementById('chatMessages');
  container.innerHTML = welcomeHtml;
  scrollToBottom();
}

async function sendQuestion(preset) {
  if (state.busy) return;
  const input = document.getElementById('questionInput');
  const question = (preset !== undefined ? preset : input.value).trim();
  if (!question) {
    toast('请输入问题');
    return;
  }
  const welcome = document.getElementById('chatWelcome');
  if (welcome) welcome.remove();
  input.value = '';
  autoResize();
  appendMessage('USER', question, [], null, null);
  state.busy = true;
  document.getElementById('sendBtn').disabled = true;
  scrollToBottom();

  // 先加一个空的 AI 消息容器，后面逐 token 追加
  const aiWrapper = createStreamingAiMessage();
  const aiContent = aiWrapper.content; // 直接操作的内容节点
  const appendToken = (token) => {
    // 逐 token 追加（可能是单个字或词）
    aiContent.textContent = (aiContent.textContent || '') + token;
    scrollToBottom();
  };

  try {
    const resp = await fetch('/api/chat/ask-stream', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Accept': 'text/event-stream' },
      body: JSON.stringify({ sessionId: state.currentSession, question })
    });
    if (!resp.ok) {
      const body = await resp.text();
      throw new Error(JSON.parse(body).message || `HTTP ${resp.status}`);
    }
    if (!resp.body || !resp.body.getReader) {
      throw new Error('浏览器不支持流式请求');
    }

    const reader = resp.body.getReader();
    const decoder = new TextDecoder('utf-8');
    let buffer = '';
    let done = false;
    while (!done) {
      const { value, done: d } = await reader.read();
      done = d;
      if (value) buffer += decoder.decode(value, { stream: true });
      // SSE 帧以 \n\n 分隔，data:xxx\n\n
      let idx;
      while ((idx = buffer.indexOf('\n\n')) !== -1) {
        const frame = buffer.slice(0, idx);
        buffer = buffer.slice(idx + 2);
        const lines = frame.split('\n');
        const dataParts = lines.filter(l => l.startsWith('data:'))
          .map(l => l.slice(5));
        if (dataParts.length === 0) continue;
        const data = dataParts.join('');
        if (data === '[DONE]') { done = true; break; }
        appendToken(data);
      }
    }
    // 渲染 markdown 格式
    aiContent.innerHTML = formatAnswer(aiContent.textContent || '');
    state.currentSession = await detectSessionId();
    if (state.currentSession) await openSession(state.currentSession);
    scrollToBottom();
    await Promise.all([loadSessions(), loadQuota()]);
  } catch (error) {
    if (!aiWrapper.parentNode) {
      // 流式消息已经挂了，补一条完整错误提示
      appendError(error.message);
    } else {
      aiContent.textContent += '\n\n⚠️ 流式中断：' + error.message;
    }
    toast(error.message, true);
    if (error.status === 429) loadQuota();
  } finally {
    state.busy = false;
    document.getElementById('sendBtn').disabled = false;
    input.focus();
  }
}

/** 创建一个空的 AI 流式消息容器，返回 { wrapper, content } 两个 DOM 节点。 */
function createStreamingAiMessage() {
  const container = document.getElementById('chatMessages');
  const wrapper = document.createElement('div');
  wrapper.className = 'msg ai';
  wrapper.innerHTML = `<div class="avatar">AI</div><div class="body"><p></p></div>`;
  container.appendChild(wrapper);
  scrollToBottom();
  return { wrapper, content: wrapper.querySelector('p') };
}

/** 从最后一个 AI 消息里推断 sessionId（后端 askStream 内部 saveMessage 已经创建 session）。 */
async function detectSessionId() {
  try {
    const sessions = await api('/api/chat/sessions');
    if (sessions && sessions.length > 0) return sessions[0].id;
  } catch (e) {}
  return state.currentSession;
}

function appendMessage(role, content, sources, createdAt, meta) {
  const container = document.getElementById('chatMessages');
  const isUser = role === 'USER';
  const wrapper = document.createElement('div');
  wrapper.className = 'msg ' + (isUser ? 'user' : 'ai');
  const avatar = isUser ? state.user.name.slice(0, 1) : 'AI';
  const body = formatAnswer(content);
  const sourceHtml = !isUser && sources && sources.length
    ? `<div class="sources">${sources.map((source) => {
        // 按 sliceType 显示图标
        const typeIcon = source.sliceType === 'TABLE' ? '📋'
          : source.sliceType === 'CODE_BLOCK' ? '💻'
          : '📝';
        // 拼接友好"出处"
        const locParts = [];
        if (source.pageIndex && source.pageIndex > 0) locParts.push(`第 ${source.pageIndex} 页`);
        if (source.heading) locParts.push(source.heading);
        const loc = locParts.length > 0 ? locParts.join(' · ') : null;
        // segmentId 存在 → 可点"查看原文"
        const canViewSource = !!source.segmentId;
        // documentId 存在 → 可点"查看原文" / 跳转 PDF
        const canJumpDoc = !!source.documentId;
        // 根据后缀判断 PDF（支持 #page=N 锚点跳转）
        const isPdf = /\.pdf$/i.test(source.documentName || '');
        return `
        <div class="source-row">
          <div class="source-top">
            <span class="idx">${source.index}</span>
            <span class="type-icon" title="${source.sliceType || 'PARAGRAPH'}">${typeIcon}</span>
            <span>${escapeHtml(source.documentName)}</span>
            ${loc ? `<span class="source-loc">${escapeHtml(loc)}</span>` : ''}
            <span class="score">相似度 ${Number(source.score).toFixed(3)}</span>
            ${canJumpDoc
              ? (isPdf
                  ? `<button class="jump-pdf-btn" data-doc="${source.documentId}" data-page="${source.pageIndex || 1}" title="跳转到 PDF 第 ${source.pageIndex || 1} 页">📖 原文${source.pageIndex ? '·P' + source.pageIndex : ''}</button>`
                  : `<button class="jump-file-btn" data-doc="${source.documentId}" title="查看原始文件">📄 原文</button>`)
              : ''}
          ${canViewSource
                  ? `<button class="view-src-btn" data-seg="${escapeHtml(source.segmentId)}" title="查看完整片段">📄 片段</button>`
                  : ''}
          </div>
          <div class="source-snippet">${escapeHtml(source.snippet)}</div>
        </div>`;
      }).join('')}</div>`
    : '';
  const metaText = isUser
    ? formatTime(createdAt || new Date().toISOString())
    : (meta
      ? `${meta.mode === 'LLM' ? '本地大模型生成' : meta.mode === 'RETRIEVAL' ? '检索摘录模式' : '未命中知识库'} · ${meta.latency} ms`
      : formatTime(createdAt));
  wrapper.innerHTML = `
    <div class="msg-avatar">${escapeHtml(avatar)}</div>
    <div class="msg-body">
      <div class="msg-bubble">${body}</div>
      <div class="msg-meta">${escapeHtml(metaText)}</div>
      ${sourceHtml}
    </div>`;
  container.appendChild(wrapper);
}

function appendError(message) {
  const container = document.getElementById('chatMessages');
  const wrapper = document.createElement('div');
  wrapper.className = 'msg ai';
  wrapper.innerHTML = `
    <div class="msg-avatar">AI</div>
    <div class="msg-body">
      <div class="msg-bubble" style="border-color:#f3c9ca;background:#fff7f7;">
        ${escapeHtml(message)}
      </div>
    </div>`;
  container.appendChild(wrapper);
}

function appendTyping() {
  const id = 'typing-' + Date.now();
  const container = document.getElementById('chatMessages');
  const wrapper = document.createElement('div');
  wrapper.className = 'msg ai';
  wrapper.id = id;
  wrapper.innerHTML = `
    <div class="msg-avatar">AI</div>
    <div class="msg-body">
      <div class="msg-bubble"><span class="typing"><i></i><i></i><i></i></span></div>
    </div>`;
  container.appendChild(wrapper);
  return id;
}

function removeTyping(id) {
  const element = document.getElementById(id);
  if (element) element.remove();
}

function scrollToBottom() {
  const container = document.getElementById('chatMessages');
  container.scrollTop = container.scrollHeight;
}

/* ==================== 文档 ==================== */
function selectFile(file) {
  if (!file) return;
  const extension = (file.name.split('.').pop() || '').toLowerCase();
  if (!['pdf', 'doc', 'docx', 'txt'].includes(extension)) {
    toast('仅支持 PDF / Word / TXT 文件', true);
    return;
  }
  if (file.size > 20 * 1024 * 1024) {
    toast('文件大小不能超过 20MB', true);
    return;
  }
  state.file = file;
  const selected = document.getElementById('selectedFile');
  selected.classList.remove('hidden');
  selected.innerHTML = `<span>${escapeHtml(file.name)} · ${formatSize(file.size)}</span>
    <a href="javascript:void(0)" id="clearFile">移除</a>`;
  document.getElementById('clearFile').addEventListener('click', clearFile);
}

function clearFile() {
  state.file = null;
  document.getElementById('fileInput').value = '';
  document.getElementById('selectedFile').classList.add('hidden');
  document.getElementById('selectedFile').innerHTML = '';
}

async function uploadDocument(asNewVersion) {
  if (!state.file) {
    toast('请先选择文件', true);
    return;
  }
  const kbId = document.getElementById('docKb').value;
  if (!kbId) {
    toast('请选择目标知识库（或先到"我的知识库"创建）', true);
    return;
  }
  const button = document.getElementById('uploadBtn');
  button.disabled = true;
  button.textContent = '上传并建立索引中...';
  const formData = new FormData();
  formData.append('file', state.file);
  formData.append('knowledgeBaseId', kbId);
  const title = document.getElementById('docTitle').value.trim();
  if (title) formData.append('title', title);
  if (asNewVersion) formData.append('newVersion', 'true');

  try {
    const view = await api('/api/documents', { method: 'POST', body: formData });
    if (view.parseStatus === 'FAILED') {
      toast('文件已保存到「' + view.knowledgeBaseName + '」，但解析失败：' + (view.parseMessage || '请检查文件内容'), true);
    } else {
      toast(`《${view.title}》上传成功到「${view.knowledgeBaseName}」，已切分 ${view.chunkCount} 个片段`);
    }
    clearFile();
    document.getElementById('docTitle').value = '';
    await loadMyDocs();
    if (state.user.role === 'ADMIN') {
      await Promise.all([loadAdminDocs(), loadOverview()]);
    }
  } catch (error) {
    if (error.status === 409) {
      const confirmed = window.confirm(error.message + '\n\n是否作为新版本继续上传？');
      if (confirmed) {
        button.disabled = false;
        button.textContent = '上传并建立索引';
        await uploadDocument(true);
        return;
      }
    } else {
      toast(error.message, true);
    }
  } finally {
    button.disabled = false;
    button.textContent = '上传并建立索引';
  }
}

async function loadMyDocs() {
  const container = document.getElementById('myDocs');
  container.innerHTML = '<div class="empty">加载中...</div>';
  try {
    state.docs = await api('/api/documents/mine');
    renderMyDocs();
  } catch (error) {
    container.innerHTML = `<div class="empty">${escapeHtml(error.message)}</div>`;
  }
}

async function loadVisibleDocs() {
  const container = document.getElementById('visibleDocs');
  container.innerHTML = '<div class="empty">加载中...</div>';
  try {
    state.visibleDocs = await api('/api/documents/visible');
    renderVisibleDocs();
  } catch (error) {
    container.innerHTML = `<div class="empty">${escapeHtml(error.message)}</div>`;
  }
}

function renderVisibleDocs() {
  const container = document.getElementById('visibleDocs');
  if (!state.visibleDocs.length) {
    container.innerHTML = '<div class="empty">当前部门暂无可检索的文档</div>';
    return;
  }
  container.innerHTML = state.visibleDocs.map((doc) => `
    <div class="doc-item">
      <div class="doc-top">
        <b title="${escapeHtml(doc.title)}">${escapeHtml(doc.title)}</b>
        ${parseStatusBadge(doc.parseStatus)}
      </div>
      <div class="doc-meta">
        <span>${escapeHtml(doc.departmentName)}</span>
        <span>v${doc.version}</span>
        <span>${doc.chunkCount} 个片段</span>
        <span>上传人 ${escapeHtml(doc.uploaderName)}</span>
        <span>${formatTime(doc.uploadTime)}</span>
      </div>
    </div>
  `).join('');
}

function renderMyDocs() {
  const container = document.getElementById('myDocs');
  if (!state.docs.length) {
    container.innerHTML = '<div class="empty">还没有上传文档，上传后系统会自动建立知识索引</div>';
    return;
  }
  container.innerHTML = state.docs.map((doc) => `
    <div class="doc-item">
      <div class="doc-top">
        <b title="${escapeHtml(doc.title)}">${escapeHtml(doc.title)}</b>
        ${docStatusBadge(doc.status)}
        ${parseStatusBadge(doc.parseStatus)}
      </div>
      <div class="doc-meta">
        <span>${escapeHtml(doc.departmentName)}</span>
        <span>v${doc.version}</span>
        <span>${doc.chunkCount} 个片段</span>
        <span>${escapeHtml(doc.fileType.toUpperCase())} · ${formatSize(doc.fileSize)}</span>
        <span>${formatTime(doc.uploadTime)}</span>
      </div>
      ${doc.parseStatus === 'FAILED' && doc.parseMessage ? `<div class="doc-error">${escapeHtml(doc.parseMessage)}</div>` : ''}
      <div class="actions" style="margin-top:9px;">
        <button class="btn btn-ghost btn-sm" data-version-id="${doc.id}">版本历史</button>
      </div>
    </div>
  `).join('');
}

async function showVersions(documentId) {
  try {
    const versions = await api(`/api/documents/${documentId}/versions`);
    const rows = versions.map((doc) => `
      <tr>
        <td>v${doc.version}</td>
        <td>${escapeHtml(doc.title)}</td>
        <td>${docStatusBadge(doc.status)}</td>
        <td>${doc.chunkCount}</td>
        <td>${escapeHtml(doc.uploaderName)}</td>
        <td>${formatTime(doc.uploadTime)}</td>
      </tr>`).join('');
    openModal('版本历史', `
      <table>
        <thead><tr><th>版本</th><th>标题</th><th>状态</th><th>片段</th><th>上传人</th><th>上传时间</th></tr></thead>
        <tbody>${rows}</tbody>
      </table>`);
  } catch (error) {
    toast(error.message, true);
  }
}

/* ==================== 管理端 ==================== */
async function loadOverview() {
  if (state.user.role !== 'ADMIN') return;
  try {
    const data = await api('/api/admin/overview');
    document.getElementById('statDocs').textContent = data.documentCount;
    document.getElementById('statChunks').textContent = data.chunkCount;
    document.getElementById('statToday').textContent = data.todayQuestions;
    document.getElementById('statTotal').textContent = data.totalQuestions;

    const hotContainer = document.getElementById('hotQuestions');
    if (!data.hotQuestions.length) {
      hotContainer.innerHTML = '<div class="empty">暂无提问数据</div>';
    } else {
      const max = Math.max(...data.hotQuestions.map((item) => item.count), 1);
      hotContainer.innerHTML = data.hotQuestions.map((item, index) => `
        <div class="hot-item">
          <span class="no">${index + 1}</span>
          <div style="flex:1;min-width:0;">
            <div class="q" title="${escapeHtml(item.question)}">${escapeHtml(item.question)}</div>
            <div class="hot-bar"><i style="width:${Math.max(6, item.count / max * 100)}%"></i></div>
          </div>
          <span class="cnt">${item.count} 次</span>
        </div>`).join('');
    }

    const body = document.getElementById('recentQaBody');
    if (!data.recentRecords.length) {
      body.innerHTML = '<tr><td colspan="4"><div class="empty">暂无问答记录</div></td></tr>';
    } else {
      body.innerHTML = data.recentRecords.map((record) => `
        <tr>
          <td style="white-space:nowrap;">${formatTime(record.createdAt)}</td>
          <td>${escapeHtml(record.userName)}</td>
          <td><div title="${escapeHtml(record.question)}" style="max-width:260px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${escapeHtml(record.question)}</div></td>
          <td>${record.sources && record.sources.length ? escapeHtml(record.sources.map((s) => s.documentName).join('、')) : '-'}</td>
        </tr>`).join('');
    }
  } catch (error) {
    toast(error.message, true);
  }
}

async function loadAdminDocs() {
  if (state.user.role !== 'ADMIN') return;
  const keyword = document.getElementById('adminDocKeyword').value.trim();
  const departmentId = document.getElementById('adminDocDept').value;
  const status = document.getElementById('adminDocStatus').value;
  const params = new URLSearchParams();
  if (keyword) params.append('keyword', keyword);
  if (departmentId) params.append('departmentId', departmentId);
  if (status) params.append('status', status);
  try {
    state.adminDocs = await api('/api/admin/documents?' + params.toString());
    renderAdminDocs();
  } catch (error) {
    toast(error.message, true);
  }
}

function renderAdminDocs() {
  const body = document.getElementById('adminDocBody');
  document.getElementById('adminDocCount').textContent = `共 ${state.adminDocs.length} 个文档`;
  if (!state.adminDocs.length) {
    body.innerHTML = '<tr><td colspan="9"><div class="empty">没有符合条件的文档</div></td></tr>';
    return;
  }
  body.innerHTML = state.adminDocs.map((doc) => `
    <tr>
      <td>
        <div class="cell-title">${escapeHtml(doc.title)}</div>
        <div class="cell-sub">${escapeHtml(doc.originalName)} · ${escapeHtml(doc.fileType.toUpperCase())} · ${formatSize(doc.fileSize)}</div>
      </td>
      <td>${escapeHtml(doc.departmentName)}</td>
      <td>${escapeHtml(doc.uploaderName)}</td>
      <td>v${doc.version}</td>
      <td>${doc.chunkCount}</td>
      <td>${parseStatusBadge(doc.parseStatus)}${doc.parseStatus === 'FAILED' && doc.parseMessage ? `<div class="cell-sub" style="color:#b93a3e;" title="${escapeHtml(doc.parseMessage)}">${escapeHtml(doc.parseMessage.slice(0, 30))}…</div>` : ''}</td>
      <td>${docStatusBadge(doc.status)}</td>
      <td style="white-space:nowrap;">${formatTime(doc.uploadTime)}</td>
      <td>
        <div class="actions">
          <button class="btn btn-ghost btn-sm" data-toggle-id="${doc.id}" data-enabled="${doc.status === 'ENABLED'}">
            ${doc.status === 'ENABLED' ? '停用' : '启用'}
          </button>
          <button class="btn btn-ghost btn-sm" data-version-id="${doc.id}">版本</button>
        </div>
      </td>
    </tr>`).join('');
}

async function toggleDocument(id, enabled) {
  try {
    const view = await api(`/api/admin/documents/${id}/status`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled })
    });
    toast(`《${view.title}》已${enabled ? '启用并重建索引' : '停用'}`);
    await Promise.all([loadAdminDocs(), loadOverview()]);
  } catch (error) {
    toast(error.message, true);
    await loadAdminDocs();
  }
}

async function reindexAll() {
  if (!window.confirm('将重新解析并向量化全部启用文档，耗时取决于文档数量，是否继续？')) return;
  const button = document.getElementById('reindexBtn');
  button.disabled = true;
  button.textContent = '重建中...';
  try {
    const count = await api('/api/admin/reindex', { method: 'POST' });
    toast(`索引重建完成，成功处理 ${count} 个文档`);
    await Promise.all([loadAdminDocs(), loadOverview()]);
  } catch (error) {
    toast(error.message, true);
  } finally {
    button.disabled = false;
    button.textContent = '重建全部索引';
  }
}

async function loadAdminQa() {
  if (state.user.role !== 'ADMIN') return;
  const keyword = document.getElementById('adminQaKeyword').value.trim();
  try {
    state.qaRecords = await api('/api/admin/qa-records?keyword=' + encodeURIComponent(keyword));
    renderAdminQa();
  } catch (error) {
    toast(error.message, true);
  }
}

function renderAdminQa() {
  const body = document.getElementById('adminQaBody');
  document.getElementById('adminQaCount').textContent = `共 ${state.qaRecords.length} 条记录`;
  if (!state.qaRecords.length) {
    body.innerHTML = '<tr><td colspan="8"><div class="empty">暂无问答记录</div></td></tr>';
    return;
  }
  body.innerHTML = state.qaRecords.map((record) => `
    <tr>
      <td style="white-space:nowrap;">${formatTime(record.createdAt)}</td>
      <td>${escapeHtml(record.userName)}<div class="cell-sub">${escapeHtml(record.loginId)}</div></td>
      <td>${escapeHtml(record.departmentName)}</td>
      <td><div style="max-width:240px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;" title="${escapeHtml(record.question)}">${escapeHtml(record.question)}</div></td>
      <td><div style="max-width:280px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;" title="${escapeHtml(record.answer)}">${escapeHtml(record.answer)}</div></td>
      <td>${record.sources && record.sources.length ? escapeHtml(record.sources.map((s) => s.documentName).join('、')) : '-'}</td>
      <td>${record.latencyMs} ms</td>
      <td><button class="btn btn-ghost btn-sm" data-qa-id="${record.id}">查看</button></td>
    </tr>`).join('');
}

function showQaDetail(record) {
  const sources = (record.sources || []).map((source) => `
    <div style="margin-top:10px;padding:10px 12px;border:1px solid var(--line);border-radius:10px;background:#fbfcff;">
      <b>${source.index}. ${escapeHtml(source.documentName)} · 第 ${source.chunkIndex} 段</b>
      <span class="muted">（相似度 ${Number(source.score).toFixed(3)}）</span>
      <div style="margin-top:6px;color:#6b7a90;">${escapeHtml(source.snippet)}</div>
    </div>`).join('');
  openModal('问答详情', `
    <p><b>提问人：</b>${escapeHtml(record.userName)}（${escapeHtml(record.loginId)} · ${escapeHtml(record.departmentName)}）</p>
    <p><b>提问时间：</b>${formatTime(record.createdAt)}　<b>耗时：</b>${record.latencyMs} ms</p>
    <p><b>问题：</b>${escapeHtml(record.question)}</p>
    <p><b>回答：</b></p>
    <div style="padding:12px 14px;border-radius:12px;background:#f8faff;line-height:1.9;">${formatAnswer(record.answer)}</div>
    <p style="margin-top:16px;"><b>引用来源：</b></p>
    ${sources || '<p class="muted">无</p>'}`);
}

/* ==================== 个人中心 ==================== */
async function loadProfile() {
  const user = state.user;
  if (!user) return;
  document.getElementById('profileLoginId').value = user.loginId || '';
  document.getElementById('profileName').value = user.name || '';
  document.getElementById('profileEmail').value = user.email || '';
  document.getElementById('profileRole').value = user.role === 'ADMIN' ? '管理员' : '学生';
  document.getElementById('profileMsg').classList.add('hidden');
  document.getElementById('pwdMsg').classList.add('hidden');
}

async function saveProfile() {
  const name = document.getElementById('profileName').value.trim();
  const email = document.getElementById('profileEmail').value.trim() || null;
  const box = document.getElementById('profileMsg');
  box.classList.add('hidden');
  try {
    const updated = await api('/api/auth/me', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, email })
    });
    state.user = updated;
    renderUser();
    toast('资料已更新');
  } catch (error) {
    box.textContent = error.message;
    box.classList.remove('hidden');
  }
}

async function changePassword() {
  const oldPassword = document.getElementById('oldPassword').value;
  const newPassword = document.getElementById('newPassword').value;
  const box = document.getElementById('pwdMsg');
  box.classList.add('hidden');
  if (!oldPassword || !newPassword) {
    box.textContent = '请输入当前密码和新密码';
    box.classList.remove('hidden');
    return;
  }
  if (newPassword.length < 6) {
    box.textContent = '新密码至少 6 位';
    box.classList.remove('hidden');
    return;
  }
  try {
    await api('/api/auth/me/password', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ oldPassword, newPassword })
    });
    document.getElementById('oldPassword').value = '';
    document.getElementById('newPassword').value = '';
    toast('密码已修改');
  } catch (error) {
    box.textContent = error.message;
    box.classList.remove('hidden');
  }
}

/* ==================== 管理员用户管理 ==================== */
async function loadAdminUsers() {
  if (!state.user || state.user.role !== 'ADMIN') return;
  const keyword = document.getElementById('adminUserKeyword').value.trim();
  const params = keyword ? '?keyword=' + encodeURIComponent(keyword) : '';
  try {
    const users = await api('/api/admin/users' + params);
    renderAdminUsers(users);
  } catch (error) {
    toast(error.message, true);
  }
}

function renderAdminUsers(users) {
  const body = document.getElementById('adminUserBody');
  document.getElementById('adminUserCount').textContent = `共 ${users.length} 个账号`;
  if (!users.length) {
    body.innerHTML = '<tr><td colspan="9"><div class="empty">没有符合条件的账号</div></td></tr>';
    return;
  }
  body.innerHTML = users.map((u) => `
    <tr>
      <td>${u.id}</td>
      <td>${escapeHtml(u.studentId || u.loginId)}</td>
      <td>${escapeHtml(u.name)}</td>
      <td>${u.email ? escapeHtml(u.email) : '-'}</td>
      <td>${badge(u.role === 'ADMIN' ? '管理员' : '学生', u.role === 'ADMIN' ? 'ok' : '')}</td>
      <td>${escapeHtml(u.departmentName)}</td>
      <td>${u.status === 1 ? badge('正常', 'ok') : badge('已停用', 'danger')}</td>
      <td style="white-space:nowrap;">${formatTime(u.createdAt)}</td>
      <td>
        <div class="actions">
          <button class="btn btn-ghost btn-sm" data-user-toggle="${u.id}" data-enabled="${u.status === 1}">
            ${u.status === 1 ? '停用' : '启用'}
          </button>
          <button class="btn btn-ghost btn-sm" data-user-reset="${u.id}">重置密码</button>
          <button class="btn btn-ghost btn-sm" data-user-delete="${u.id}">删除</button>
        </div>
      </td>
    </tr>`).join('');
}

async function toggleUserStatus(id, newStatus) {
  try {
    await api(`/api/admin/users/${id}/status`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ status: newStatus })
    });
    toast(newStatus === 1 ? '已启用' : '已停用');
    await loadAdminUsers();
  } catch (error) {
    toast(error.message, true);
  }
}

async function resetUserPassword(id) {
  const confirmed = window.confirm('确认重置该账号的密码？新密码将只显示一次');
  if (!confirmed) return;
  try {
    const temp = await api(`/api/admin/users/${id}/reset-password`, { method: 'POST' });
    openModal('密码已重置', `<p>临时密码：<b style="font-size:18px;letter-spacing:1px;">${escapeHtml(temp)}</b></p><p class="muted">请立即告知对方并提醒登录后修改</p>`);
  } catch (error) {
    toast(error.message, true);
  }
}

async function deleteUser(id) {
  const confirmed = window.confirm('确认删除该账号？此操作不可恢复');
  if (!confirmed) return;
  try {
    await api(`/api/admin/users/${id}`, { method: 'DELETE' });
    toast('已删除');
    await loadAdminUsers();
  } catch (error) {
    toast(error.message, true);
  }
}

/* ==================== 知识库（KB） ==================== */
async function loadKbOptions() {
  const kbs = await api('/api/kb');
  const sel = document.getElementById('docKb');
  const writable = kbs.filter((k) => k.ownerUserId === state.user.id || k.scope === 'COURSE' && k.departmentId === 0);
  if (!writable.length) writable = kbs;
  sel.innerHTML = writable.map((k) => `<option value="${k.id}">${escapeHtml(k.name)}${k.scope === 'COURSE' ? ' 🏫' : ' 🔒'}</option>`).join('');
}

async function loadKbs() {
  try {
    const kbs = await api('/api/kb');
    renderKbs(kbs);
  } catch (error) {
    toast(error.message, true);
  }
}

function renderKbs(kbs) {
  const body = document.getElementById('kbBody');
  if (!kbs.length) {
    body.innerHTML = '<tr><td colspan="9"><div class="empty">你还没有任何知识库，创建一个吧</div></td></tr>';
    return;
  }
  body.innerHTML = kbs.map((k) => `
    <tr>
      <td>${k.id}</td>
      <td>${escapeHtml(k.name)}</td>
      <td>${k.scope === 'PRIVATE' ? badge('个人', '') : badge('课程共享', 'ok')}</td>
      <td>${k.courseName ? escapeHtml(k.courseName) : '-'}</td>
      <td>${k.memberCount}</td>
      <td>${k.docCount}</td>
      <td>${k.status === 'ACTIVE' ? badge('启用', 'ok') : badge('已归档', '')}</td>
      <td style="white-space:nowrap;">${formatTime(k.createdAt)}</td>
      <td>
        <div class="actions">
          ${k.ownerUserId === state.user.id
            ? `<button class="btn btn-ghost btn-sm" data-kb-archive="${k.id}">归档</button>`
            : `<span class="muted" style="font-size:11px;">只读</span>`}
        </div>
      </td>
    </tr>`).join('');
}

document.addEventListener('click', async (e) => {
  // PDF 页码跳转按钮 —— 在 iframe 弹窗里打开并自动跳转 #page=N
  const jumpPdfBtn = e.target.closest('.jump-pdf-btn');
  if (jumpPdfBtn) {
    e.preventDefault();
    const docId = jumpPdfBtn.dataset.doc;
    const page = jumpPdfBtn.dataset.page || 1;
    openPdfViewer(docId, parseInt(page, 10));
    return;
  }

  // 非 PDF 文件 —— 浏览器下载/预览
  const jumpFileBtn = e.target.closest('.jump-file-btn');
  if (jumpFileBtn) {
    e.preventDefault();
    const docId = jumpFileBtn.dataset.doc;
    window.open(`/api/documents/${docId}/file`, '_blank');
    return;
  }

  // 查看片段原文（segmentId）
  const viewSrcBtn = e.target.closest('.view-src-btn');
  if (viewSrcBtn) {
    e.preventDefault();
    e.stopPropagation();
    const segId = viewSrcBtn.dataset.seg;
    if (!segId) return;
    try {
      const data = await api(`/api/documents/chunks/${encodeURIComponent(segId)}/content`);
      showSourceModal(data);
    } catch (err) {
      toast('加载原文失败：' + err.message, true);
    }
    return;
  }

  const archiveBtn = e.target.closest('[data-kb-archive]');
  if (archiveBtn) {
    const id = archiveBtn.dataset.kbArchive;
    const ok = window.confirm('确认归档此知识库？归档后其中文档也不可见');
    if (!ok) return;
    try {
      await api(`/api/kb/${id}/archive`, { method: 'POST' });
      toast('已归档');
      await loadKbs();
    } catch (err) {
      toast(err.message, true);
    }
  }
});

async function createKb() {
  const name = document.getElementById('kbName').value.trim();
  const scope = document.getElementById('kbScope').value;
  const courseName = document.getElementById('kbCourse').value.trim() || null;
  if (!name) { toast('请输入知识库名称', true); return; }
  try {
    await api('/api/kb', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, scope, courseName })
    });
    document.getElementById('kbName').value = '';
    document.getElementById('kbCourse').value = '';
    toast('知识库已创建');
    await Promise.all([loadKbs(), loadKbOptions()]);
  } catch (error) {
    toast(error.message, true);
  }
}

document.addEventListener('DOMContentLoaded', () => {
  const btn = document.getElementById('createKbBtn');
  if (btn && !btn.dataset.bound) {
    btn.addEventListener('click', createKb);
    btn.dataset.bound = '1';
  }
});
