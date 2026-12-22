(function () {
  var source = new EventSource("/__kassina/events");
  var overlay = null;
  var pending = 0;
  var scriptSelector = 'script[src="/__kassina/reload.js"]';

  function ensureOverlay() {
    if (overlay) return overlay;
    overlay = document.createElement("div");
    overlay.id = "kassina-reload-error";
    overlay.setAttribute("role", "alert");
    overlay.style.cssText = [
      "position:fixed",
      "left:16px",
      "right:16px",
      "bottom:16px",
      "z-index:2147483647",
      "padding:16px 18px",
      "background:#1f2b31",
      "color:#dce6ea",
      "border:1px solid #c17b84",
      "font:15px/1.45 Outfit, Segoe UI, sans-serif",
      "box-shadow:0 12px 40px rgba(0,0,0,.35)"
    ].join(";");
    document.documentElement.appendChild(overlay);
    return overlay;
  }

  function showError(file, message) {
    var box = ensureOverlay();
    box.replaceChildren();
    var title = document.createElement("strong");
    title.textContent = "Kassina could not reload";
    title.style.cssText = "display:block;margin:0 0 8px;font:650 1.05rem/1.2 Literata, Georgia, serif";
    var detail = document.createElement("p");
    detail.style.cssText = "margin:0;color:#8aa0aa;white-space:pre-wrap";
    detail.textContent = (file ? file + "\n" : "") + (message || "The page failed to render.");
    box.appendChild(title);
    box.appendChild(detail);
  }

  function hideError() {
    if (overlay) {
      overlay.remove();
      overlay = null;
    }
  }

  function stripReload(root) {
    root.querySelectorAll(scriptSelector).forEach(function (node) {
      node.remove();
    });
  }

  function currentNonce() {
    var tagged = document.querySelector("script[nonce], style[nonce]");
    return tagged ? tagged.nonce : "";
  }

  function ensureReloadScript() {
    if (document.querySelector(scriptSelector)) return;
    var script = document.createElement("script");
    script.src = "/__kassina/reload.js";
    var nonce = currentNonce();
    if (nonce) script.nonce = nonce;
    document.body.appendChild(script);
  }

  function patchStyle(nextDoc) {
    var nextStyle = nextDoc.getElementById("kassina-style");
    var current = document.getElementById("kassina-style");
    var nonce = currentNonce();
    if (nextStyle && current) {
      current.textContent = nextStyle.textContent;
    } else if (nextStyle && !current) {
      var imported = document.importNode(nextStyle, true);
      if (nonce) imported.nonce = nonce;
      document.head.appendChild(imported);
    } else if (!nextStyle && current) {
      current.remove();
    }
  }

  function patchBody(nextDoc) {
    stripReload(nextDoc);
    if (!nextDoc.body || !nextDoc.body.querySelector("*")) {
      throw new Error("Reload returned an empty page.");
    }
    var current = document.body.cloneNode(true);
    stripReload(current);
    if (current.innerHTML === nextDoc.body.innerHTML) {
      ensureReloadScript();
      return;
    }
    var x = window.scrollX;
    var y = window.scrollY;
    var active = document.activeElement;
    var activeId = active && active.id;
    document.body.replaceChildren.apply(
      document.body,
      Array.from(nextDoc.body.childNodes).map(function (node) {
        return document.importNode(node, true);
      })
    );
    ensureReloadScript();
    window.scrollTo(x, y);
    if (activeId) {
      var restored = document.getElementById(activeId);
      if (restored) restored.focus();
    }
  }

  function applyReload() {
    var ticket = ++pending;
    fetch(location.href, { cache: "no-store", headers: { Accept: "text/html" } })
      .then(function (res) {
        return res.text().then(function (html) {
          return { ok: res.ok, html: html };
        });
      })
      .then(function (result) {
        if (ticket !== pending) return;
        if (!result.ok) {
          showError("", result.html.replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim());
          return;
        }
        var nextDoc = new DOMParser().parseFromString(result.html, "text/html");
        patchStyle(nextDoc);
        document.title = nextDoc.title;
        patchBody(nextDoc);
        hideError();
      })
      .catch(function (err) {
        if (ticket !== pending) return;
        showError("", err && err.message ? err.message : "Reload failed.");
      });
  }

  source.addEventListener("reload", applyReload);
  source.addEventListener("kass-error", function (event) {
    var payload = {};
    try {
      payload = JSON.parse(event.data);
    } catch (_err) {
      payload = { message: event.data };
    }
    showError(payload.file, payload.message);
  });
})();
