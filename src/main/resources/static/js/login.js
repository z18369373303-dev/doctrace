const form = document.getElementById('loginForm');
const loginIdInput = document.getElementById('loginId');
const passwordInput = document.getElementById('password');
const errorBox = document.getElementById('loginError');
const loginBtn = document.getElementById('loginBtn');

const loginWrap = document.getElementById('loginFormWrap');
const registerWrap = document.getElementById('registerFormWrap');

// ============ 切换登录/注册 ============
document.getElementById('goRegister').addEventListener('click', () => {
  loginWrap.classList.add('hidden');
  registerWrap.classList.remove('hidden');
});
document.getElementById('goLogin').addEventListener('click', () => {
  registerWrap.classList.add('hidden');
  loginWrap.classList.remove('hidden');
});

// ============ 登录 ============
document.querySelectorAll('.demo-accounts button').forEach((button) => {
  button.addEventListener('click', () => {
    const [account, password] = button.dataset.account.split('|');
    loginIdInput.value = account;
    passwordInput.value = password;
    errorBox.classList.add('hidden');
    passwordInput.focus();
  });
});

form.addEventListener('submit', async (event) => {
  event.preventDefault();
  errorBox.classList.add('hidden');
  const loginId = loginIdInput.value.trim();
  const password = passwordInput.value;
  if (!loginId || !password) {
    showError('请输入学号和密码');
    return;
  }
  loginBtn.disabled = true;
  loginBtn.textContent = '登录中...';
  try {
    const response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ loginId, password })
    });
    const result = await response.json();
    if (!response.ok || !result.success) {
      showError(result.message || '登录失败');
      return;
    }
    location.href = '/';
  } catch (error) {
    showError('网络异常，请稍后重试');
  } finally {
    loginBtn.disabled = false;
    loginBtn.textContent = '登 录';
  }
});

function showError(message) {
  errorBox.textContent = message;
  errorBox.classList.remove('hidden');
}

// ============ 注册 ============
const regForm = document.getElementById('registerForm');
const regError = document.getElementById('registerError');
const regBtn = document.getElementById('registerBtn');

regForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  regError.classList.add('hidden');
  const loginId = document.getElementById('regLoginId').value.trim();
  const name = document.getElementById('regName').value.trim();
  const email = document.getElementById('regEmail').value.trim() || null;
  const password = document.getElementById('regPassword').value;

  if (!loginId || !name || !password) {
    showRegisterError('请填写学号、姓名和密码');
    return;
  }
  if (password.length < 6) {
    showRegisterError('密码至少 6 位');
    return;
  }
  regBtn.disabled = true;
  regBtn.textContent = '注册中...';
  try {
    const response = await fetch('/api/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ loginId, name, email, password })
    });
    const result = await response.json();
    if (!response.ok || !result.success) {
      showRegisterError(result.message || '注册失败');
      return;
    }
    location.href = '/';
  } catch (error) {
    showRegisterError('网络异常，请稍后重试');
  } finally {
    regBtn.disabled = false;
    regBtn.textContent = '注 册';
  }
});

function showRegisterError(message) {
  regError.textContent = message;
  regError.classList.remove('hidden');
}

// 已登录用户直接进入系统
fetch('/api/auth/me')
  .then((response) => {
    if (response.ok) {
      location.href = '/';
    }
  })
  .catch(() => {
  });
