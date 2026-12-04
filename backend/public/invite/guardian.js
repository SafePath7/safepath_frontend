'use strict';

const element = (id) => document.getElementById(id);
const code = new URL(location.href).searchParams.get('code') || '';
const firebaseConfig = {
  apiKey: 'AIzaSyA6yAnhtLD_iW8GlnbQBIbssJJe1mxLW_g',
  authDomain: 'sidepj-ba5ab.firebaseapp.com',
  projectId: 'sidepj-ba5ab',
};

function showError(error) {
  const messages = {
    'auth/popup-closed-by-user': '로그인이 취소됐어요. 다시 시도해 주세요.',
    'auth/popup-blocked': '팝업이 차단됐어요. 기본 브라우저에서 이 링크를 다시 열어 주세요.',
    'auth/operation-not-supported-in-this-environment': '기본 브라우저에서 이 링크를 다시 열어 주세요.',
    'auth/unauthorized-domain': '이 도메인에서 Google 로그인을 사용할 수 없어요.',
  };
  element('error').textContent = messages[error.code] || error.message;
  element('error').hidden = false;
}

async function request(user, path, options = {}) {
  const response = await fetch('/api' + path, {
    ...options,
    cache: 'no-store',
    headers: { ...options.headers, Authorization: 'Bearer ' + (await user.getIdToken()) },
  });
  const data = await response.json().catch(() => null);
  if (response.status === 401 || response.status === 403) {
    throw new Error('SafePath 앱에 등록한 계정인지 확인해 주세요.');
  }
  if (!response.ok || !data) {
    throw new Error(response.status < 500 && data?.message
      ? data.message
      : '현재 요청을 처리할 수 없어요. 잠시 후 다시 시도해 주세요.');
  }
  return data;
}

function start() {
  if (!/^[0-9]{1,19}\.[0-9]{1,19}\.[A-Za-z0-9_-]{43}$/.test(code)) {
    throw new Error('올바른 초대 링크가 아니에요. 받은 카카오톡의 링크를 다시 열어 주세요.');
  }

  firebase.initializeApp(firebaseConfig);
  const auth = firebase.auth();
  auth.languageCode = 'ko';
  let verifiedUid = null;
  let busy = false;
  let finished = false;

  function updateButtons() {
    element('login').disabled = busy;
    element('logout').disabled = busy;
    element('accept').disabled = busy || finished || !verifiedUid || auth.currentUser?.uid !== verifiedUid;
  }

  async function action(task) {
    if (busy || finished) return;
    busy = true;
    element('error').hidden = true;
    updateButtons();
    try {
      await task();
    } catch (error) {
      showError(error);
    } finally {
      busy = false;
      updateButtons();
    }
  }

  auth.onAuthStateChanged(async (user) => {
    if (finished) return;
    verifiedUid = null;
    element('error').hidden = true;
    element('sign-in').hidden = Boolean(user);
    element('verification').hidden = !user;
    element('account').textContent = user ? 'SafePath 계정을 확인하고 있어요.' : '';
    updateButtons();
    if (!user) return;

    try {
      await request(user, '/users/me');
      if (auth.currentUser?.uid !== user.uid || finished) return;
      verifiedUid = user.uid;
      const account = user.email || user.displayName || 'SafePath 계정';
      element('account').textContent = account + '으로 확인됐어요.';
    } catch (error) {
      if (auth.currentUser?.uid !== user.uid || finished) return;
      element('account').textContent = 'SafePath 계정을 확인하지 못했어요.';
      showError(error);
    }
    updateButtons();
  });

  element('login').addEventListener('click', () =>
    action(() => auth.signInWithPopup(new firebase.auth.GoogleAuthProvider())),
  );
  element('logout').addEventListener('click', () => action(() => auth.signOut()));
  element('accept').addEventListener('click', () => {
    const user = auth.currentUser;
    if (!user || user.uid !== verifiedUid) return;
    action(async () => {
      const result = await request(user, '/guardian-invitations/accept', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ code }),
      });
      if (result.status !== 'ACCEPTED') throw new Error('초대를 수락하지 못했어요.');
      finished = true;
      element('request-info').hidden = true;
      element('description').textContent = '친구 요청을 수락했어요.';
      element('status').textContent = (result.userName || '초대한 사람') + '의 보호자로 등록됐어요.';
    });
  });

  element('description').textContent = 'SafePath 친구 초대가 도착했어요.';
  element('request-info').hidden = false;
}

try {
  start();
} catch (error) {
  element('description').textContent = '요청을 확인할 수 없어요.';
  showError(error);
}
