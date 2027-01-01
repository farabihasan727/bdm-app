// Stands in for the browser that an add-on from a store expects. Everything happens inside the open page: the add-on's own
// programs, the part that works behind the pages, and what the two tell each other.
function bullsAddOn(it) {
  var base = 'https://add-on.invalid/', id = it.manifest.name ? 'bull-browser-add-on' : '', isTop = window.top === window;
  function nothing() {}
  function complain(error) { console.error(error && error.stack || error); }
  // Chrome's programs pass a function for the answer, Firefox's wait for a promise. Both work.
  function give(value, all) {
    var answer = Promise.resolve(value), last = all && all[all.length - 1];
    if (typeof last !== 'function') return answer;
    answer.then(function (found) { last(found); }).catch(complain);
  }
  function Event() {
    var list = [];
    return {
      addListener: function (one) { if (typeof one === 'function' && list.indexOf(one) < 0) list.push(one); },
      removeListener: function (one) { list = list.filter(function (other) { return other !== one; }); },
      hasListener: function (one) { return list.indexOf(one) >= 0; },
      hasListeners: function () { return list.length > 0; },
      tell: function () { var all = arguments; return list.slice().map(function (one) { try { return one.apply(null, all); } catch (error) { complain(error); } }); },
      all: function () { return list.slice(); }
    };
  }

  // ---- what it keeps, for each site
  var changed = Event();
  function Area(name) {
    var box = 'addon:' + name + ':', own = Event();
    function names() { return GM_listValues().filter(function (key) { return key.indexOf(box) === 0; }).map(function (key) { return key.slice(box.length); }); }
    function read(wanted) {
      var found = {};
      if (wanted === null || wanted === undefined || typeof wanted === 'function') names().forEach(function (key) { found[key] = GM_getValue(box + key); });
      else if (typeof wanted === 'string' || Array.isArray(wanted)) [].concat(wanted).forEach(function (key) { var value = GM_getValue(box + key); if (value !== undefined) found[key] = value; });
      else Object.keys(wanted).forEach(function (key) { found[key] = GM_getValue(box + key, wanted[key]); });
      return found;
    }
    function tell(changes) {
      if (!Object.keys(changes).length) return;
      Promise.resolve().then(function () { changed.tell(changes, name); own.tell(changes, name); });
    }
    function write(values) {
      var changes = {};
      Object.keys(values).forEach(function (key) {
        var old = GM_getValue(box + key), next = values[key];
        if (next === undefined || JSON.stringify(old) === JSON.stringify(next)) return;
        GM_setValue(box + key, next);
        changes[key] = old === undefined ? { newValue: next } : { oldValue: old, newValue: next };
      });
      tell(changes);
    }
    function remove(keys) {
      var changes = {};
      [].concat(keys).forEach(function (key) {
        var old = GM_getValue(box + key);
        if (old === undefined) return;
        GM_deleteValue(box + key);
        changes[key] = { oldValue: old };
      });
      tell(changes);
    }
    return {
      get: function (wanted) { return give(read(wanted), arguments); },
      set: function (values) { write(values); return give(undefined, arguments); },
      remove: function (keys) { remove(keys); return give(undefined, arguments); },
      clear: function () { remove(names()); return give(undefined, arguments); },
      getBytesInUse: function () { return give(0, arguments); },
      getKeys: function () { return give(names(), arguments); },
      setAccessLevel: function () { return give(undefined, arguments); },
      onChanged: own, QUOTA_BYTES: 5242880, QUOTA_BYTES_PER_ITEM: 8192, MAX_ITEMS: 512
    };
  }
  var storage = { local: Area('local'), sync: Area('sync'), session: Area('session'), managed: Area('managed'), onChanged: changed };

  // ---- its words
  function getMessage(name, parts) {
    name = String(name);
    if (name === '@@extension_id') return id;
    if (name === '@@ui_locale') return it.language.replace('-', '_');
    var found = it.messages[name.toLowerCase()];
    if (!found) return '';
    parts = parts === undefined || parts === null ? [] : [].concat(parts);
    function fill(text) { return text.replace(/\$(\$|[1-9])/g, function (all, sign) { return sign === '$' ? '$' : parts[sign - 1] === undefined ? '' : String(parts[sign - 1]); }); }
    var places = {};
    Object.keys(found.placeholders || {}).forEach(function (key) { places[key.toLowerCase()] = found.placeholders[key].content || ''; });
    return fill(String(found.message).replace(/\$([\w@]+)\$/g, function (all, key) { return key.toLowerCase() in places ? places[key.toLowerCase()] : all; }));
  }
  var i18n = {
    getMessage: getMessage,
    getUILanguage: function () { return it.language; },
    getAcceptLanguages: function () { return give([].concat(navigator.languages), arguments); },
    detectLanguage: function () { return give({ isReliable: false, languages: [] }, arguments); }
  };

  // ---- its files
  var isWatching = false;
  // A site may forbid foreign programs. The add-on's own are here already, so they start without being loaded.
  function use(element) {
    var address = element.src || element.href || '';
    if (address.indexOf(base) !== 0 || element.__bulls) return;
    var name = address.slice(base.length).split(/[?#]/)[0], program = it.programs[name];
    if (!program) return;
    element.__bulls = true;
    try { program.call(window); } catch (error) { complain(error); }
    // The browser reports that it could not load the file. Nobody else has to hear that.
    element.addEventListener('error', function (event) { event.stopImmediatePropagation(); }, true);
    setTimeout(function () { element.dispatchEvent(new window.Event('load')); }, 0);
  }
  function watch() {
    if (isWatching) return;
    isWatching = true;
    new MutationObserver(function (all) {
      all.forEach(function (change) { change.addedNodes.forEach(function (node) { if (node.nodeName === 'SCRIPT') use(node); }); });
    }).observe(document, { childList: true, subtree: true });
  }
  function getURL(path) {
    path = String(path || '').replace(/^\.?\//, '');
    var name = path.split(/[?#]/)[0];
    if (it.programs[name]) watch();
    else if (it.files[name]) return it.files[name];
    return base + path;
  }

  // ---- messages between the part in the page and the part behind it
  var page = { message: Event(), connect: Event() }, behind = { message: Event(), connect: Event() };
  var tab = { id: 1, index: 0, windowId: 1, active: true, highlighted: true, pinned: false, incognito: false, status: 'complete' };
  function here() { return Object.assign({}, tab, { url: location.href, title: document.title, width: innerWidth, height: innerHeight }); }
  function copy(value) { try { return value === undefined ? undefined : JSON.parse(JSON.stringify(value)); } catch (error) { return value; } }
  function send(to, message, sender) {
    message = copy(message);
    return new Promise(function (done) {
      var waits = false, list = to.message.all();
      list.forEach(function (one) {
        var answer;
        try { answer = one(message, sender, function (value) { done(copy(value)); }); } catch (error) { return complain(error); }
        if (answer === true) waits = true;
        else if (answer && typeof answer.then === 'function') { waits = true; answer.then(function (value) { done(copy(value)); }, function (error) { complain(error); done(undefined); }); }
      });
      if (!waits) Promise.resolve().then(function () { done(undefined); });
    });
  }
  function connect(to, about, sender) {
    function Port(other) {
      var port = { name: about && about.name || '', sender: sender, onMessage: Event(), onDisconnect: Event() };
      port.postMessage = function (message) { message = copy(message); setTimeout(function () { var twin = other(); if (twin) twin.onMessage.tell(message, twin); }, 0); };
      port.disconnect = function () { var twin = other(); if (twin) twin.onDisconnect.tell(twin); };
      return port;
    }
    var far = null, near = Port(function () { return far; });
    far = Port(function () { return near; });
    setTimeout(function () { to.connect.tell(far); }, 0);
    return near;
  }
  function Runtime(own, other) {
    function sender() { return { id: id, url: location.href, origin: location.origin, frameId: isTop ? 0 : 1, tab: here() }; }
    return {
      id: id, lastError: undefined, onMessage: own.message, onConnect: own.connect, onMessageExternal: Event(), onConnectExternal: Event(),
      onInstalled: installed, onStartup: Event(), onSuspend: Event(), onUpdateAvailable: Event(),
      getManifest: function () { return copy(it.manifest); },
      getURL: getURL,
      sendMessage: function () {
        // An id may come first, and options may come after the message.
        var all = [].slice.call(arguments), plain = all.filter(function (one) { return typeof one !== 'function'; });
        var message = plain.length > 1 && typeof plain[0] === 'string' && (plain[0] === id || plain[0] === '') ? plain[1] : plain[0];
        return give(other ? send(other, message, sender()) : undefined, all);
      },
      connect: function (first, second) { return connect(other || { connect: Event() }, typeof first === 'object' ? first : second, sender()); },
      getPlatformInfo: function () { return give({ os: 'android', arch: 'arm64' }, arguments); },
      getBrowserInfo: function () { return give({ name: 'Firefox', vendor: 'Mozilla', version: '150.0', buildID: '' }, arguments); },
      openOptionsPage: nothing, setUninstallURL: function () { return give(undefined, arguments); }, reload: nothing, requestUpdateCheck: nothing
    };
  }
  var installed = Event();

  // Whatever else the part behind the pages asks for exists, but does nothing.
  function Rest(known) {
    var made = {};
    return new Proxy(known, {
      has: function () { return true; },
      get: function (own, key) {
        if (key in own) return own[key];
        if (typeof key !== 'string' || key === 'then' || key === 'toJSON' || key === 'browser') return undefined;
        return made[key] || (made[key] = Space({}));
      }
    });
  }
  function Space(known) {
    var made = {};
    return new Proxy(known, {
      get: function (own, key) {
        if (key in own) return own[key];
        if (typeof key !== 'string' || key === 'then' || key === 'toJSON') return undefined;
        if (made[key]) return made[key];
        if (/^on[A-Z]/.test(key)) return (made[key] = Event());
        if (/^[A-Z][A-Z_]*$/.test(key)) return undefined;
        if (/^[A-Z]/.test(key)) return (made[key] = Space({}));
        return (made[key] = function () { return give(undefined, arguments); });
      }
    });
  }

  var extension = { getURL: getURL, inIncognitoContext: false };
  var inPage = { runtime: Runtime(page, it.behind && isTop ? behind : null), storage: storage, i18n: i18n, extension: extension };

  function startBehind() {
    var updated = Event(), moved = Event(), completed = Event();
    function toPage(tabId, message) { return give(send(page, message, { id: id }), arguments); }
    var all = Rest({
      runtime: Space(Runtime(behind, null)), storage: storage, i18n: i18n, extension: extension,
      tabs: Space({
        query: function () { return give([here()], arguments); }, get: function () { return give(here(), arguments); }, getCurrent: function () { return give(here(), arguments); },
        sendMessage: toPage, connect: function (tabId, about) { return connect(page, about, { id: id }); }, onUpdated: updated,
        insertCSS: function (tabId, about) { if (about && about.code) GM_addStyle(about.code); return give(undefined, arguments); }
      }),
      windows: Space({ getCurrent: function () { return give({ id: 1, focused: true, type: 'normal' }, arguments); }, getAll: function () { return give([{ id: 1, focused: true, type: 'normal' }], arguments); } }),
      webNavigation: Space({ onHistoryStateUpdated: moved, onCompleted: completed }),
      permissions: Space({ contains: function () { return give(true, arguments); }, request: function () { return give(false, arguments); }, getAll: function () { return give({ permissions: [], origins: [] }, arguments); } }),
      scripting: Space({
        insertCSS: function (about) { if (about && about.css) GM_addStyle(about.css); return give(undefined, arguments); },
        executeScript: function (about) {
          var result;
          if (about && about.func) try { result = about.func.apply(window, about.args || []); } catch (error) { complain(error); }
          return give(Promise.resolve(result).then(function (value) { return [{ frameId: 0, result: value }]; }), arguments);
        },
        getRegisteredContentScripts: function () { return give([], arguments); }
      })
    });
    var own = { chrome: all, skipWaiting: function () { return Promise.resolve(); }, clients: { claim: function () { return Promise.resolve(); }, matchAll: function () { return Promise.resolve([]); } }, registration: {} };
    own.addEventListener = function (kind, work, how) { if (!/^(install|activate|fetch|message|push)$/.test(kind)) window.addEventListener(kind, work, how); };
    if (it.isFirefox) own.browser = all;
    var self = new Proxy(own, {
      has: function () { return true; },
      get: function (known, key) {
        if (key === 'self' || key === 'globalThis' || key === 'window') return self;
        if (key in known) return known[key];
        var value = window[key];
        return typeof value === 'function' && !/^[A-Z]/.test(String(key)) ? value.bind(window) : value;
      }
    });
    try { Promise.resolve(it.behind(all, it.isFirefox ? all : undefined, all, it.isFirefox ? all : undefined, self, self)).catch(complain); } catch (error) { complain(error); }
    var mark = 'addon-version', before = GM_getValue(mark), version = it.manifest.version;
    if (before !== version) {
      GM_setValue(mark, version);
      installed.tell(before ? { reason: 'update', previousVersion: before } : { reason: 'install' });
    }
    function tell(isMove) {
      var about = { tabId: 1, frameId: 0, url: location.href, timeStamp: Date.now() };
      updated.tell(1, isMove ? { url: location.href } : { status: 'loading', url: location.href }, here());
      updated.tell(1, { status: 'complete' }, here());
      if (isMove) moved.tell(about); else completed.tell(about);
    }
    if (document.readyState === 'complete') setTimeout(tell, 0); else window.addEventListener('load', function () { tell(false); });
    if (window.navigation && navigation.addEventListener) {
      var last = location.href;
      navigation.addEventListener('currententrychange', function () { if (location.href !== last) { last = location.href; tell(true); } });
    }
  }

  // ---- start
  var address = location.href.split('#')[0];
  function fits(rule) { try { return new RegExp(rule).test(address); } catch (error) { return false; } }
  var groups = it.groups.filter(function (group) {
    return (group.frames || isTop) && group.on.some(fits) && !group.not.some(fits) && (!group.also.length || group.also.some(fits));
  });
  if (!groups.length) return;
  // First, so that it can hear what the others say when they start.
  if (it.behind && isTop) startBehind();
  groups.forEach(function (group) {
    if (group.css) GM_addStyle(group.css);
    function start() { try { group.run(inPage, it.isFirefox ? inPage : undefined, inPage, it.isFirefox ? inPage : undefined); } catch (error) { complain(error); } }
    if (group.at === 'document_start') start();
    else if (document.readyState !== 'loading') setTimeout(start, 0);
    else document.addEventListener('DOMContentLoaded', function () { if (group.at === 'document_end') start(); else setTimeout(start, 0); });
  });
}
