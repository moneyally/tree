/*
 * Secretgram mini app bridge: window.Secretgram.WebApp, with the
 * compatibility alias window.Telegram.WebApp (the global name lives in one
 * place: WebAppNames.COMPAT, substituted for __COMPAT__ when injected;
 * 변호사 확인 필요, docs/BOTFATHER_SPEC.md 7.6).
 *
 * Our own implementation of the documented Mini Apps API
 * (https://core.telegram.org/bots/webapps: 72 members, 87 sub-object
 * members, 44 events) on the reference client's event protocol
 * (ui/web/BotWebViewContainer.java): out through
 * window.TelegramWebviewProxy.postEvent(type, json), in through
 * window.__COMPAT__.WebView.receiveEvent(type, data). Pages that load the
 * official script instead talk the same protocol to the app.
 */
(function () {
  'use strict';
  var COMPAT = '__COMPAT__', OWN = 'Secretgram', VERSION = '__VERSION__', PLATFORM = '__PLATFORM__';
  var ns = window[COMPAT] = window[COMPAT] || {};
  if (ns.WebApp && ns.WebApp.__secretgram) return;

  // ---- WebView: the transport ------------------------------------------
  var handlers = {};
  function postEvent(type, data, cb) {
    var json = data === undefined || data === null ? '' : JSON.stringify(data);
    try {
      if (window.TelegramWebviewProxy && window.TelegramWebviewProxy.postEvent) {
        window.TelegramWebviewProxy.postEvent(type, json);
      } else if (window.TelegramWebviewProxyMessage && window.TelegramWebviewProxyMessage.postMessage) {
        window.TelegramWebviewProxyMessage.postMessage(JSON.stringify({ eventType: type, eventData: json }));
      } else {
        throw new Error('no bridge');
      }
      if (cb) cb();
    } catch (e) {
      if (cb) cb(e);
    }
  }
  function receiveEvent(type, data) {
    var list = handlers[type] || [];
    for (var i = 0; i < list.length; i++) {
      try { list[i](type, data); } catch (e) { setTimeout(function () { throw e; }); }
    }
  }
  function on(type, fn) { (handlers[type] = handlers[type] || []).push(fn); }
  function off(type, fn) {
    var l = handlers[type]; if (!l) return;
    var i = l.indexOf(fn); if (i >= 0) l.splice(i, 1);
  }
  var hash = {};
  try {
    var h = (location.hash || '').replace(/^#/, '');
    h.split('&').forEach(function (p) {
      if (!p) return;
      var i = p.indexOf('=');
      var k = decodeURIComponent(i < 0 ? p : p.slice(0, i));
      hash[k] = i < 0 ? '' : decodeURIComponent(p.slice(i + 1).replace(/\+/g, ' '));
    });
  } catch (e) {}
  var stored = {};
  try { stored = JSON.parse(sessionStorage.getItem('__secretgram_webapp') || '{}') || {}; } catch (e) {}
  function param(k) { return hash[k] !== undefined ? hash[k] : stored[k]; }
  try {
    var keep = {};
    ['tgWebAppData', 'tgWebAppVersion', 'tgWebAppPlatform', 'tgWebAppThemeParams', 'tgWebAppShowSettings', 'tgWebAppFullscreen', 'tgWebAppStartParam']
      .forEach(function (k) { var v = param(k); if (v !== undefined) keep[k] = v; });
    sessionStorage.setItem('__secretgram_webapp', JSON.stringify(keep));
  } catch (e) {}
  ns.WebView = { initParams: hash, isIframe: false, onEvent: on, offEvent: off, postEvent: postEvent, receiveEvent: receiveEvent, callEventCallbacks: function () {} };

  // ---- helpers -----------------------------------------------------------
  var WebApp = { __secretgram: true };
  var appHandlers = {};
  function emit(name) {
    var args = Array.prototype.slice.call(arguments, 1);
    (appHandlers[name] || []).slice().forEach(function (fn) {
      try { fn.apply(WebApp, args); } catch (e) { setTimeout(function () { throw e; }); }
    });
  }
  function vAtLeast(v) {
    var a = String(VERSION).split('.'), b = String(v).split('.');
    for (var i = 0; i < Math.max(a.length, b.length); i++) {
      var x = parseInt(a[i] || 0, 10), y = parseInt(b[i] || 0, 10);
      if (x !== y) return x > y;
    }
    return true;
  }
  function parseInit(s) {
    var o = {};
    if (!s) return o;
    s.split('&').forEach(function (p) {
      var i = p.indexOf('='); if (i < 0) return;
      var k = decodeURIComponent(p.slice(0, i)), v = decodeURIComponent(p.slice(i + 1).replace(/\+/g, ' '));
      if (k === 'user' || k === 'receiver' || k === 'chat') { try { v = JSON.parse(v); } catch (e) {} }
      else if (k === 'auth_date' || k === 'can_send_after') { v = parseInt(v, 10); }
      o[k] = v;
    });
    return o;
  }
  function color(c) {
    if (typeof c !== 'string') return null;
    c = c.trim();
    if (/^#[0-9a-f]{3}$/i.test(c)) return ('#' + c[1] + c[1] + c[2] + c[2] + c[3] + c[3]).toLowerCase();
    if (/^#[0-9a-f]{6}$/i.test(c)) return c.toLowerCase();
    var m = /^rgba?\((\d+),\s*(\d+),\s*(\d+)/.exec(c);
    if (m) return '#' + [m[1], m[2], m[3]].map(function (n) { return ('0' + parseInt(n, 10).toString(16)).slice(-2); }).join('');
    return null;
  }
  function dark(c) {
    c = color(c); if (!c) return false;
    var r = parseInt(c.substr(1, 2), 16), g = parseInt(c.substr(3, 2), 16), b = parseInt(c.substr(5, 2), 16);
    return Math.sqrt(0.299 * r * r + 0.587 * g * g + 0.114 * b * b) < 120;
  }
  function css(name, value) { try { document.documentElement.style.setProperty(name, value); } catch (e) {} }
  var reqSeq = 0;
  function reqId() { return 'r' + (++reqSeq) + '_' + Date.now(); }
  var pending = {};
  function request(type, data, evOk, evFail, done) {
    var id = reqId(); data = data || {}; data.req_id = id;
    pending[id] = done;
    postEvent(type, data);
  }
  function settle(type, d) {
    if (!d || !d.req_id || !pending[d.req_id]) return;
    var cb = pending[d.req_id]; delete pending[d.req_id]; cb(type, d);
  }

  // ---- state from the launch ---------------------------------------------
  var initData = param('tgWebAppData') || '';
  var themeParams = {};
  try { themeParams = JSON.parse(param('tgWebAppThemeParams') || '{}') || {}; } catch (e) {}
  var platform = param('tgWebAppPlatform') || PLATFORM;
  var viewportHeight = window.innerHeight, viewportStableHeight = window.innerHeight, isExpanded = false;
  var safeArea = { top: 0, bottom: 0, left: 0, right: 0 }, contentSafeArea = { top: 0, bottom: 0, left: 0, right: 0 };
  var headerColorKey = 'bg_color', headerColor = null, backgroundColorKey = 'bg_color', backgroundColor = null, bottomBarColorKey = 'bottom_bar_bg_color', bottomBarColor = null;
  var closingConfirmation = false, verticalSwipes = true, isFullscreen = param('tgWebAppFullscreen') === '1' || param('tgWebAppFullscreen') === 'true', orientationLocked = false, isActive = true;

  function applyTheme() {
    Object.keys(themeParams).forEach(function (k) {
      var c = color(themeParams[k]); if (c) { themeParams[k] = c; css('--tg-theme-' + k.replace(/_/g, '-'), c); }
    });
    css('--tg-color-scheme', WebApp.colorScheme);
  }
  function applyViewport() {
    css('--tg-viewport-height', viewportHeight + 'px');
    css('--tg-viewport-stable-height', viewportStableHeight + 'px');
  }
  function applySafe() {
    ['top', 'bottom', 'left', 'right'].forEach(function (s) {
      css('--tg-safe-area-inset-' + s, (safeArea[s] || 0) + 'px');
      css('--tg-content-safe-area-inset-' + s, (contentSafeArea[s] || 0) + 'px');
    });
  }
  function resolve(key, fallback) { return themeParams[key] || fallback || null; }

  // ---- WebApp: fields -------------------------------------------------------
  Object.defineProperties(WebApp, {
    initData: { get: function () { return initData; }, enumerable: true },
    initDataUnsafe: { value: parseInit(initData), enumerable: true },
    version: { get: function () { return VERSION; }, enumerable: true },
    platform: { get: function () { return platform; }, enumerable: true },
    colorScheme: { get: function () { return dark(themeParams.bg_color || '#ffffff') ? 'dark' : 'light'; }, enumerable: true },
    themeParams: { get: function () { return themeParams; }, enumerable: true },
    isActive: { get: function () { return isActive; }, enumerable: true },
    isExpanded: { get: function () { return isExpanded; }, enumerable: true },
    viewportHeight: { get: function () { return viewportHeight - (bottomButtons.height || 0); }, enumerable: true },
    viewportStableHeight: { get: function () { return viewportStableHeight - (bottomButtons.height || 0); }, enumerable: true },
    headerColor: { get: function () { return headerColor || resolve(headerColorKey); }, enumerable: true },
    backgroundColor: { get: function () { return backgroundColor || resolve(backgroundColorKey); }, enumerable: true },
    bottomBarColor: { get: function () { return bottomBarColor || resolve(bottomBarColorKey, themeParams.secondary_bg_color); }, enumerable: true },
    isClosingConfirmationEnabled: { get: function () { return closingConfirmation; }, set: function (v) { setClosing(!!v); }, enumerable: true },
    isVerticalSwipesEnabled: { get: function () { return verticalSwipes; }, set: function (v) { setSwipes(!!v); }, enumerable: true },
    isFullscreen: { get: function () { return isFullscreen; }, enumerable: true },
    isOrientationLocked: { get: function () { return orientationLocked; }, set: function (v) { setOrientation(!!v); }, enumerable: true },
    safeAreaInset: { get: function () { return safeArea; }, enumerable: true },
    contentSafeAreaInset: { get: function () { return contentSafeArea; }, enumerable: true },
  });

  function setClosing(v) { closingConfirmation = v; postEvent('web_app_setup_closing_behavior', { need_confirmation: v }); }
  function setSwipes(v) { verticalSwipes = v; postEvent('web_app_setup_swipe_behavior', { allow_vertical_swipe: v }); }
  function setOrientation(v) { orientationLocked = v; postEvent('web_app_toggle_orientation_lock', { locked: v }); }

  // ---- BackButton -------------------------------------------------------------
  var backVisible = false;
  var BackButton = {};
  Object.defineProperty(BackButton, 'isVisible', { get: function () { return backVisible; }, set: function (v) { backVisible = !!v; postEvent('web_app_setup_back_button', { is_visible: backVisible }); }, enumerable: true });
  BackButton.onClick = function (fn) { WebApp.onEvent('backButtonClicked', fn); return BackButton; };
  BackButton.offClick = function (fn) { WebApp.offEvent('backButtonClicked', fn); return BackButton; };
  BackButton.show = function () { BackButton.isVisible = true; return BackButton; };
  BackButton.hide = function () { BackButton.isVisible = false; return BackButton; };

  // ---- SettingsButton ---------------------------------------------------------
  var settingsVisible = param('tgWebAppShowSettings') === 'true';
  var SettingsButton = {};
  Object.defineProperty(SettingsButton, 'isVisible', { get: function () { return settingsVisible; }, set: function (v) { settingsVisible = !!v; postEvent('web_app_setup_settings_button', { is_visible: settingsVisible }); }, enumerable: true });
  SettingsButton.onClick = function (fn) { WebApp.onEvent('settingsButtonClicked', fn); return SettingsButton; };
  SettingsButton.offClick = function (fn) { WebApp.offEvent('settingsButtonClicked', fn); return SettingsButton; };
  SettingsButton.show = function () { SettingsButton.isVisible = true; return SettingsButton; };
  SettingsButton.hide = function () { SettingsButton.isVisible = false; return SettingsButton; };

  // ---- BottomButton (MainButton, SecondaryButton) ------------------------------
  var bottomButtons = { height: 0 };
  function BottomButton(type) {
    var main = type === 'main';
    var st = { text: main ? 'Continue' : 'Cancel', color: null, textColor: null, isVisible: false, isActive: true, hasShineEffect: false, position: main ? undefined : 'left', isProgressVisible: false, iconCustomEmojiId: null };
    var b = { type: type };
    function defColor() { return main ? (themeParams.button_color || '#2481cc') : (themeParams.bottom_bar_bg_color || themeParams.secondary_bg_color || '#ffffff'); }
    function defText() { return main ? (themeParams.button_text_color || '#ffffff') : (themeParams.button_color || '#2481cc'); }
    function send() {
      var p = { is_visible: st.isVisible, is_active: st.isActive, is_progress_visible: st.isProgressVisible, text: st.text, color: st.color || defColor(), text_color: st.textColor || defText(), has_shine_effect: st.hasShineEffect };
      if (!main) p.position = st.position;
      if (st.iconCustomEmojiId) p.icon_custom_emoji_id = st.iconCustomEmojiId;
      postEvent(main ? 'web_app_setup_main_button' : 'web_app_setup_secondary_button', p);
    }
    function prop(name, check) {
      Object.defineProperty(b, name, { get: function () { return name === 'color' ? (st.color || defColor()) : name === 'textColor' ? (st.textColor || defText()) : st[name]; }, set: function (v) { var x = check ? check(v) : v; if (x === undefined) return; st[name] = x; send(); }, enumerable: true });
    }
    prop('text', function (v) { v = String(v).trim(); if (!v.length || v.length > 64) throw Error('WebApp: Bottom button text is invalid'); return v; });
    prop('color', function (v) { return v ? (color(v) || undefined) : null; });
    prop('textColor', function (v) { return v ? (color(v) || undefined) : null; });
    prop('isVisible', function (v) { return !!v; });
    prop('isActive', function (v) { return !!v; });
    prop('hasShineEffect', function (v) { return !!v; });
    prop('iconCustomEmojiId', function (v) { return v ? String(v) : null; });
    if (!main) prop('position', function (v) { return ['left', 'right', 'top', 'bottom'].indexOf(v) >= 0 ? v : undefined; });
    Object.defineProperty(b, 'isProgressVisible', { get: function () { return st.isProgressVisible; }, enumerable: true });
    var ev = main ? 'mainButtonClicked' : 'secondaryButtonClicked';
    b.setText = function (t) { b.text = t; return b; };
    b.onClick = function (fn) { WebApp.onEvent(ev, fn); return b; };
    b.offClick = function (fn) { WebApp.offEvent(ev, fn); return b; };
    b.show = function () { b.isVisible = true; return b; };
    b.hide = function () { b.isVisible = false; return b; };
    b.enable = function () { b.isActive = true; return b; };
    b.disable = function () { b.isActive = false; return b; };
    b.showProgress = function (leaveActive) { st.isActive = !!leaveActive; st.isProgressVisible = true; send(); return b; };
    b.hideProgress = function () { if (!st.isActive) st.isActive = true; st.isProgressVisible = false; send(); return b; };
    b.setParams = function (p) {
      p = p || {};
      if ('text' in p) { var t = String(p.text).trim(); if (t.length && t.length <= 64) st.text = t; }
      if ('color' in p) st.color = p.color ? color(p.color) : null;
      if ('text_color' in p) st.textColor = p.text_color ? color(p.text_color) : null;
      if ('is_visible' in p) st.isVisible = !!p.is_visible;
      if ('is_active' in p) st.isActive = !!p.is_active;
      if ('has_shine_effect' in p) st.hasShineEffect = !!p.has_shine_effect;
      if (!main && 'position' in p && ['left', 'right', 'top', 'bottom'].indexOf(p.position) >= 0) st.position = p.position;
      if ('icon_custom_emoji_id' in p) st.iconCustomEmojiId = p.icon_custom_emoji_id ? String(p.icon_custom_emoji_id) : null;
      send(); return b;
    };
    return b;
  }
  var MainButton = BottomButton('main'), SecondaryButton = BottomButton('secondary');

  // ---- HapticFeedback ----------------------------------------------------------
  var HapticFeedback = {
    impactOccurred: function (style) {
      if (['light', 'medium', 'heavy', 'rigid', 'soft'].indexOf(style) < 0) throw Error('WebApp: Haptic impact style is invalid');
      postEvent('web_app_trigger_haptic_feedback', { type: 'impact', impact_style: style }); return HapticFeedback;
    },
    notificationOccurred: function (type) {
      if (['error', 'success', 'warning'].indexOf(type) < 0) throw Error('WebApp: Haptic notification type is invalid');
      postEvent('web_app_trigger_haptic_feedback', { type: 'notification', notification_type: type }); return HapticFeedback;
    },
    selectionChanged: function () { postEvent('web_app_trigger_haptic_feedback', { type: 'selection_change' }); return HapticFeedback; },
  };

  // ---- CloudStorage (web_app_invoke_custom_method) -------------------------------
  function custom(method, params, cb) {
    request('web_app_invoke_custom_method', { method: method, params: params }, null, null, function (t, d) {
      if (!cb) return;
      if (d.error) cb(d.error, null); else cb(null, d.result);
    });
  }
  function keyOk(k) { return typeof k === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(k); }
  var CloudStorage = {
    setItem: function (key, value, cb) {
      if (!keyOk(key)) { if (cb) cb('KEY_INVALID'); return CloudStorage; }
      value = String(value); if (value.length > 4096) { if (cb) cb('VALUE_INVALID'); return CloudStorage; }
      custom('saveStorageValue', { key: key, value: value }, cb && function (e) { cb(e, !e); }); return CloudStorage;
    },
    getItem: function (key, cb) { return CloudStorage.getItems([key], function (e, r) { cb(e, e ? null : r[key]); }); },
    getItems: function (keys, cb) {
      for (var i = 0; i < keys.length; i++) if (!keyOk(keys[i])) { cb('KEY_INVALID', null); return CloudStorage; }
      custom('getStorageValues', { keys: keys }, cb); return CloudStorage;
    },
    removeItem: function (key, cb) { return CloudStorage.removeItems([key], cb); },
    removeItems: function (keys, cb) {
      for (var i = 0; i < keys.length; i++) if (!keyOk(keys[i])) { if (cb) cb('KEY_INVALID'); return CloudStorage; }
      custom('deleteStorageValues', { keys: keys }, cb && function (e) { cb(e, !e); }); return CloudStorage;
    },
    getKeys: function (cb) { custom('getStorageKeys', {}, cb); return CloudStorage; },
  };

  // ---- DeviceStorage / SecureStorage --------------------------------------------
  function localStore(prefix, secure) {
    var s = {};
    function call(op, data, cb, pick) {
      request('web_app_' + prefix + '_' + op, data, null, null, function (t, d) {
        if (!cb) return;
        if (/_failed$/.test(t)) cb(d.error || 'UNKNOWN_ERROR', null); else cb(null, pick(d));
      });
      return s;
    }
    s.setItem = function (k, v, cb) { return call('save_key', { key: String(k), value: v === null || v === undefined ? null : String(v) }, cb, function () { return true; }); };
    s.getItem = function (k, cb) { return call('get_key', { key: String(k) }, cb, function (d) { return secure ? (d.value === undefined ? null : d.value) : (d.value === undefined ? null : d.value); }); };
    s.removeItem = function (k, cb) { return s.setItem(k, null, cb); };
    s.clear = function (cb) { return call('clear', {}, cb, function () { return true; }); };
    if (secure) {
      s.getItem = function (k, cb) { return call('get_key', { key: String(k) }, cb && function (e, d) { cb(e, d ? d.value : null, d ? !!d.can_restore : false); }, function (d) { return d; }); };
      s.restoreItem = function (k, cb) { return call('restore_key', { key: String(k) }, cb, function (d) { return d.value; }); };
    }
    return s;
  }
  var DeviceStorage = localStore('device_storage', false), SecureStorage = localStore('secure_storage', true);

  // ---- BiometricManager -----------------------------------------------------------
  var bio = { isInited: false, isBiometricAvailable: false, biometricType: 'unknown', isAccessRequested: false, isAccessGranted: false, isBiometricTokenSaved: false, deviceId: '' };
  var bioInit = [], bioAuth = null, bioToken = null, bioAccess = null;
  var BiometricManager = {};
  Object.keys(bio).forEach(function (k) { Object.defineProperty(BiometricManager, k, { get: function () { return bio[k]; }, enumerable: true }); });
  BiometricManager.init = function (cb) { if (bio.isInited) { if (cb) cb(); return BiometricManager; } if (cb) bioInit.push(cb); postEvent('web_app_biometry_get_info'); return BiometricManager; };
  BiometricManager.requestAccess = function (p, cb) {
    if (!bio.isInited) throw Error('WebApp: BiometricManager should be inited before using.');
    bioAccess = cb || null; postEvent('web_app_biometry_request_access', { reason: (p && p.reason) || '' }); return BiometricManager;
  };
  BiometricManager.authenticate = function (p, cb) {
    if (!bio.isInited) throw Error('WebApp: BiometricManager should be inited before using.');
    bioAuth = cb || null; postEvent('web_app_biometry_request_auth', { reason: (p && p.reason) || '' }); return BiometricManager;
  };
  BiometricManager.updateBiometricToken = function (token, cb) {
    if (!bio.isInited) throw Error('WebApp: BiometricManager should be inited before using.');
    bioToken = cb || null; postEvent('web_app_biometry_update_token', { token: token || '' }); return BiometricManager;
  };
  BiometricManager.openSettings = function () { postEvent('web_app_biometry_open_settings'); return BiometricManager; };

  // ---- Sensors ------------------------------------------------------------------
  function sensor(kind, fields, ev) {
    var s = { isStarted: false }, v = {}, startCb = null, stopCb = null;
    fields.forEach(function (f) { v[f] = null; Object.defineProperty(s, f, { get: function () { return v[f]; }, enumerable: true }); });
    var started = false;
    Object.defineProperty(s, 'isStarted', { get: function () { return started; }, enumerable: true });
    s.start = function (p, cb) {
      p = p || {}; startCb = cb || null;
      var d = { refresh_rate: Math.min(1000, Math.max(20, p.refresh_rate || 1000)) };
      if (kind === 'device_orientation') d.need_absolute = !!p.need_absolute;
      postEvent('web_app_start_' + kind, d); return s;
    };
    s.stop = function (cb) { stopCb = cb || null; postEvent('web_app_stop_' + kind); return s; };
    on(kind + '_started', function () { started = true; if (startCb) { startCb(true); startCb = null; } emit(ev + 'Started'); });
    on(kind + '_stopped', function () { started = false; if (stopCb) { stopCb(true); stopCb = null; } emit(ev + 'Stopped'); });
    on(kind + '_failed', function (t, d) { if (startCb) { startCb(false); startCb = null; } if (stopCb) { stopCb(false); stopCb = null; } emit(ev + 'Failed', { error: d && d.error }); });
    on(kind + '_changed', function (t, d) { fields.forEach(function (f) { if (d && f in d) v[f] = d[f]; }); emit(ev + 'Changed'); });
    return s;
  }
  var Accelerometer = sensor('accelerometer', ['x', 'y', 'z'], 'accelerometer');
  var Gyroscope = sensor('gyroscope', ['x', 'y', 'z'], 'gyroscope');
  var DeviceOrientation = sensor('device_orientation', ['absolute', 'alpha', 'beta', 'gamma'], 'deviceOrientation');

  // ---- LocationManager ------------------------------------------------------------
  var loc = { isInited: false, isLocationAvailable: false, isAccessRequested: false, isAccessGranted: false };
  var locInit = [], locGet = [];
  var LocationManager = {};
  Object.keys(loc).forEach(function (k) { Object.defineProperty(LocationManager, k, { get: function () { return loc[k]; }, enumerable: true }); });
  LocationManager.init = function (cb) { if (loc.isInited) { if (cb) cb(); return LocationManager; } if (cb) locInit.push(cb); postEvent('web_app_check_location'); return LocationManager; };
  LocationManager.getLocation = function (cb) {
    if (!loc.isInited) throw Error('WebApp: LocationManager should be inited before using.');
    locGet.push(cb); postEvent('web_app_request_location'); return LocationManager;
  };
  LocationManager.openSettings = function () { postEvent('web_app_open_location_settings'); return LocationManager; };

  // ---- Serverless: the bot owner's own endpoints, called by the app -----------
  // (a POST to <mini app origin>/serverless/<name> with the launch's initData;
  // MiniApps.callServerless). Promise and callback.
  var Serverless = {
    call: function (name, input, cb) {
      if (typeof input === 'function') { cb = input; input = undefined; }
      var p = typeof Promise !== 'undefined' ? new Promise(function (ok, no) {
        custom('serverless.call', { name: String(name), input: input === undefined ? null : input }, function (e, r) {
          if (cb) cb(e || null, e ? null : r);
          if (e) no(e); else ok(r);
        });
      }) : null;
      if (p) p.catch(function () {});
      return p;
    },
  };

  // ---- methods --------------------------------------------------------------------
  var popupCb = null, qrCb = null, clipCb = {}, writeCb = null, contactCb = null, homeCb = null, shareCb = null, emojiCb = null, emojiAccessCb = null, downloadCb = null, invoiceCbs = {}, chatCbs = {};
  WebApp.BackButton = BackButton; WebApp.MainButton = MainButton; WebApp.SecondaryButton = SecondaryButton; WebApp.SettingsButton = SettingsButton;
  WebApp.HapticFeedback = HapticFeedback; WebApp.CloudStorage = CloudStorage; WebApp.BiometricManager = BiometricManager;
  WebApp.Accelerometer = Accelerometer; WebApp.DeviceOrientation = DeviceOrientation; WebApp.Gyroscope = Gyroscope; WebApp.LocationManager = LocationManager;
  WebApp.DeviceStorage = DeviceStorage; WebApp.SecureStorage = SecureStorage; WebApp.Serverless = Serverless;

  WebApp.isVersionAtLeast = vAtLeast;
  function setColor(kind, c) {
    var key = null, val = null;
    if (c === 'bg_color' || c === 'secondary_bg_color' || (kind === 'bottom' && c === 'bottom_bar_bg_color')) key = c;
    else { val = color(c); if (!val) throw Error('WebApp: Color format is invalid'); }
    if (kind === 'header') { headerColorKey = key; headerColor = val; postEvent('web_app_set_header_color', key ? { color_key: key } : { color: val }); }
    else if (kind === 'background') { backgroundColorKey = key; backgroundColor = val; postEvent('web_app_set_background_color', { color: val || resolve(key) }); }
    else { bottomBarColorKey = key; bottomBarColor = val; postEvent('web_app_set_bottom_bar_color', { color: val || resolve(key, themeParams.secondary_bg_color) }); }
  }
  WebApp.setHeaderColor = function (c) { setColor('header', c); };
  WebApp.setBackgroundColor = function (c) { setColor('background', c); };
  WebApp.setBottomBarColor = function (c) { setColor('bottom', c); };
  WebApp.enableClosingConfirmation = function () { setClosing(true); };
  WebApp.disableClosingConfirmation = function () { setClosing(false); };
  WebApp.enableVerticalSwipes = function () { setSwipes(true); };
  WebApp.disableVerticalSwipes = function () { setSwipes(false); };
  WebApp.requestFullscreen = function () { postEvent('web_app_request_fullscreen'); };
  WebApp.exitFullscreen = function () { postEvent('web_app_exit_fullscreen'); };
  WebApp.lockOrientation = function () { setOrientation(true); };
  WebApp.unlockOrientation = function () { setOrientation(false); };
  WebApp.addToHomeScreen = function () { postEvent('web_app_add_to_home_screen'); };
  WebApp.checkHomeScreenStatus = function (cb) { homeCb = cb || null; postEvent('web_app_check_home_screen'); };
  WebApp.onEvent = function (name, fn) { (appHandlers[name] = appHandlers[name] || []).push(fn); };
  WebApp.offEvent = function (name, fn) { var l = appHandlers[name]; if (!l) return; var i = l.indexOf(fn); if (i >= 0) l.splice(i, 1); };
  WebApp.sendData = function (data) {
    if (!data || !data.length) throw Error('WebApp: Data is required');
    if (unescape(encodeURIComponent(data)).length > 4096) throw Error('WebApp: Data is too long');
    postEvent('web_app_data_send', { data: data });
  };
  WebApp.switchInlineQuery = function (query, types) {
    var allowed = ['users', 'bots', 'groups', 'channels'];
    types = types || [];
    for (var i = 0; i < types.length; i++) if (allowed.indexOf(types[i]) < 0) throw Error('WebApp: Inline query choose chat type is invalid');
    postEvent('web_app_switch_inline_query', { query: query || '', chat_types: types });
  };
  WebApp.openLink = function (url, options) {
    var a = document.createElement('a'); a.href = url;
    if (a.protocol !== 'http:' && a.protocol !== 'https:') throw Error('WebApp: Url protocol is not supported');
    options = options || {};
    postEvent('web_app_open_link', { url: a.href, try_instant_view: !!options.try_instant_view, try_browser: options.try_browser || '' });
  };
  WebApp.openTelegramLink = function (url, options) {
    var a = document.createElement('a'); a.href = url;
    if (a.protocol !== 'http:' && a.protocol !== 'https:' && a.protocol !== 'tree:') throw Error('WebApp: Url protocol is not supported');
    var path = a.protocol === 'tree:' ? url.replace(/^tree:\/\//, '') : a.pathname + a.search;
    postEvent('web_app_open_tg_link', { path_full: path, force_request: !!(options && options.force_request) });
  };
  WebApp.openInvoice = function (url, cb) {
    var slug = String(url).replace(/^.*\/(\$|invoice\/)/, '');
    invoiceCbs[slug] = cb || null; postEvent('web_app_open_invoice', { slug: slug });
  };
  WebApp.shareToStory = function (media, p) {
    p = p || {};
    var d = { media_url: media }; if (p.text) d.text = p.text; if (p.widget_link) d.widget_link = { url: p.widget_link.url, name: p.widget_link.name };
    postEvent('web_app_share_to_story', d);
  };
  WebApp.shareMessage = function (id, cb) { shareCb = cb || null; postEvent('web_app_send_prepared_message', { id: id }); };
  WebApp.setEmojiStatus = function (id, p, cb) {
    if (typeof p === 'function') { cb = p; p = {}; }
    emojiCb = cb || null; var d = { custom_emoji_id: String(id) }; if (p && p.duration) d.duration = p.duration;
    postEvent('web_app_set_emoji_status', d);
  };
  WebApp.requestEmojiStatusAccess = function (cb) { emojiAccessCb = cb || null; postEvent('web_app_request_emoji_status_access'); };
  WebApp.downloadFile = function (p, cb) {
    if (!p || !p.url || !p.file_name) throw Error('WebApp: DownloadFileParams is invalid');
    downloadCb = cb || null; postEvent('web_app_request_file_download', { url: p.url, file_name: p.file_name });
  };
  WebApp.hideKeyboard = function () { postEvent('web_app_hide_keyboard'); };
  WebApp.showPopup = function (p, cb) {
    p = p || {};
    var msg = String(p.message || '').trim();
    if (!msg.length || msg.length > 256) throw Error('WebApp: Popup message is invalid');
    var title = p.title ? String(p.title).trim() : '';
    if (title.length > 64) throw Error('WebApp: Popup title is too long');
    var buttons = (p.buttons || [{ type: 'close' }]).map(function (b, i) {
      var t = b.type || 'default', o = { id: b.id !== undefined ? String(b.id) : '', type: t };
      if (t === 'default' || t === 'destructive') { o.text = String(b.text || '').trim(); if (!o.text.length || o.text.length > 64) throw Error('WebApp: Popup button text is invalid'); }
      return o;
    });
    if (!buttons.length || buttons.length > 3) throw Error('WebApp: Popup buttons count is invalid');
    popupCb = cb || null;
    postEvent('web_app_open_popup', { title: title, message: msg, buttons: buttons });
  };
  WebApp.showAlert = function (message, cb) { WebApp.showPopup({ message: message }, cb ? function () { cb(); } : null); };
  WebApp.showConfirm = function (message, cb) {
    WebApp.showPopup({ message: message, buttons: [{ type: 'ok', id: 'ok' }, { type: 'cancel' }] }, cb ? function (id) { cb(id === 'ok'); } : null);
  };
  WebApp.showScanQrPopup = function (p, cb) { qrCb = cb || null; postEvent('web_app_open_scan_qr_popup', { text: (p && p.text) || '' }); };
  WebApp.closeScanQrPopup = function () { postEvent('web_app_close_scan_qr_popup'); };
  WebApp.readTextFromClipboard = function (cb) { var id = reqId(); clipCb[id] = cb || null; postEvent('web_app_read_text_from_clipboard', { req_id: id }); };
  WebApp.requestWriteAccess = function (cb) { writeCb = cb || null; postEvent('web_app_request_write_access'); };
  WebApp.requestContact = function (cb) { contactCb = cb || null; postEvent('web_app_request_phone'); };
  WebApp.requestChat = function (id, cb) { chatCbs[String(id)] = cb || null; postEvent('web_app_request_chat', { req_id: String(id) }); };
  WebApp.ready = function () { postEvent('web_app_ready'); };
  WebApp.expand = function () { postEvent('web_app_expand'); };
  WebApp.close = function (o) { postEvent('web_app_close', o && o.return_back ? { return_back: true } : {}); };

  // ---- events from the app -------------------------------------------------------
  on('theme_changed', function (t, d) { if (d && d.theme_params) { themeParams = d.theme_params; applyTheme(); } emit('themeChanged'); });
  on('viewport_changed', function (t, d) {
    if (!d) return;
    if (d.height) { viewportHeight = d.height; if (d.is_state_stable) viewportStableHeight = d.height; }
    isExpanded = !!d.is_expanded; applyViewport();
    emit('viewportChanged', { isStateStable: !!d.is_state_stable });
  });
  on('safe_area_changed', function (t, d) { if (d) { safeArea = { top: d.top || 0, bottom: d.bottom || 0, left: d.left || 0, right: d.right || 0 }; applySafe(); } emit('safeAreaChanged'); });
  on('content_safe_area_changed', function (t, d) { if (d) { contentSafeArea = { top: d.top || 0, bottom: d.bottom || 0, left: d.left || 0, right: d.right || 0 }; applySafe(); } emit('contentSafeAreaChanged'); });
  on('visibility_changed', function (t, d) { isActive = !!(d && d.is_visible); emit(isActive ? 'activated' : 'deactivated'); });
  on('main_button_pressed', function () { emit('mainButtonClicked'); });
  on('secondary_button_pressed', function () { emit('secondaryButtonClicked'); });
  on('back_button_pressed', function () { emit('backButtonClicked'); });
  on('settings_button_pressed', function () { emit('settingsButtonClicked'); });
  on('invoice_closed', function (t, d) { var cb = invoiceCbs[d.slug]; delete invoiceCbs[d.slug]; if (cb) cb(d.status); emit('invoiceClosed', { url: d.slug, status: d.status }); });
  on('popup_closed', function (t, d) { var id = d && d.button_id !== undefined ? d.button_id : null; var cb = popupCb; popupCb = null; if (cb) cb(id); emit('popupClosed', { button_id: id }); });
  on('qr_text_received', function (t, d) { if (qrCb && qrCb(d.data) === true) WebApp.closeScanQrPopup(); emit('qrTextReceived', { data: d.data }); });
  on('scan_qr_popup_closed', function () { qrCb = null; emit('scanQrPopupClosed'); });
  on('clipboard_text_received', function (t, d) { var cb = clipCb[d.req_id]; delete clipCb[d.req_id]; var v = d.data === undefined ? null : d.data; if (cb) cb(v); emit('clipboardTextReceived', { data: v }); });
  on('write_access_requested', function (t, d) { var cb = writeCb; writeCb = null; if (cb) cb(d.status === 'allowed'); emit('writeAccessRequested', { status: d.status }); });
  on('phone_requested', function (t, d) { var cb = contactCb; contactCb = null; if (cb) cb(d.status === 'sent', { status: d.status }); emit('contactRequested', { status: d.status }); });
  on('biometry_info_received', function (t, d) {
    bio.isInited = true; bio.isBiometricAvailable = !!d.available; bio.biometricType = d.type || 'unknown';
    bio.isAccessRequested = !!d.access_requested; bio.isAccessGranted = !!d.access_granted; bio.isBiometricTokenSaved = !!d.token_saved; bio.deviceId = d.device_id || '';
    var l = bioInit; bioInit = []; l.forEach(function (cb) { cb(); });
    if (bioAccess) { var cb = bioAccess; bioAccess = null; cb(bio.isAccessGranted); }
    emit('biometricManagerUpdated');
  });
  on('biometry_auth_requested', function (t, d) { var ok = d.status === 'authorized'; var cb = bioAuth; bioAuth = null; if (cb) cb(ok, ok ? d.token : undefined); emit('biometricAuthRequested', ok ? { isAuthenticated: true, biometricToken: d.token } : { isAuthenticated: false }); });
  on('biometry_token_updated', function (t, d) { var ok = d.status === 'updated' || d.status === 'removed'; bio.isBiometricTokenSaved = d.status === 'updated'; var cb = bioToken; bioToken = null; if (cb) cb(ok); emit('biometricTokenUpdated', { isUpdated: ok }); });
  on('fullscreen_changed', function (t, d) { isFullscreen = !!d.is_fullscreen; emit('fullscreenChanged'); });
  on('fullscreen_failed', function (t, d) { emit('fullscreenFailed', { error: d.error }); });
  on('home_screen_added', function () { emit('homeScreenAdded'); });
  on('home_screen_checked', function (t, d) { var cb = homeCb; homeCb = null; if (cb) cb(d.status); emit('homeScreenChecked', { status: d.status }); });
  on('location_checked', function (t, d) {
    loc.isInited = true; loc.isLocationAvailable = !!d.available; loc.isAccessRequested = !!d.access_requested; loc.isAccessGranted = !!d.access_granted;
    var l = locInit; locInit = []; l.forEach(function (cb) { cb(); }); emit('locationManagerUpdated');
  });
  on('location_requested', function (t, d) {
    var data = d && d.available !== false ? { latitude: d.latitude, longitude: d.longitude, altitude: d.altitude === undefined ? null : d.altitude, course: d.course === undefined ? null : d.course, speed: d.speed === undefined ? null : d.speed, horizontal_accuracy: d.horizontal_accuracy === undefined ? null : d.horizontal_accuracy, vertical_accuracy: d.vertical_accuracy === undefined ? null : d.vertical_accuracy, course_accuracy: d.course_accuracy === undefined ? null : d.course_accuracy, speed_accuracy: d.speed_accuracy === undefined ? null : d.speed_accuracy } : null;
    var l = locGet; locGet = []; l.forEach(function (cb) { cb(data); }); emit('locationRequested', { locationData: data });
  });
  on('prepared_message_sent', function () { var cb = shareCb; shareCb = null; if (cb) cb(true); emit('shareMessageSent'); });
  on('prepared_message_failed', function (t, d) { var cb = shareCb; shareCb = null; if (cb) cb(false); emit('shareMessageFailed', { error: d.error }); });
  on('emoji_status_set', function () { var cb = emojiCb; emojiCb = null; if (cb) cb(true); emit('emojiStatusSet'); });
  on('emoji_status_failed', function (t, d) { var cb = emojiCb; emojiCb = null; if (cb) cb(false); emit('emojiStatusFailed', { error: d.error }); });
  on('emoji_status_access_requested', function (t, d) { var cb = emojiAccessCb; emojiAccessCb = null; if (cb) cb(d.status === 'allowed'); emit('emojiStatusAccessRequested', { status: d.status }); });
  on('file_download_requested', function (t, d) { var cb = downloadCb; downloadCb = null; if (cb) cb(d.status === 'downloading'); emit('fileDownloadRequested', { status: d.status }); });
  on('requested_chat_sent', function (t, d) { var cb = chatCbs[d.req_id]; delete chatCbs[d.req_id]; if (cb) cb(true); });
  on('requested_chat_failed', function (t, d) { var cb = d && chatCbs[d.req_id]; if (d) delete chatCbs[d.req_id]; if (cb) cb(false); });
  ['custom_method_invoked', 'device_storage_key_saved', 'device_storage_key_received', 'device_storage_cleared', 'device_storage_failed',
    'secure_storage_key_saved', 'secure_storage_key_received', 'secure_storage_cleared', 'secure_storage_failed', 'secure_storage_key_restored']
    .forEach(function (e) { on(e, settle); });

  ns.WebApp = WebApp;
  ns.Utils = ns.Utils || {};
  window[OWN] = window[OWN] || {};
  window[OWN].WebApp = WebApp;
  window[OWN].WebView = ns.WebView;
  applyTheme(); applyViewport(); applySafe();
  postEvent('web_app_request_theme');
  postEvent('web_app_request_viewport');
  postEvent('web_app_request_safe_area');
  postEvent('web_app_request_content_safe_area');
})();
