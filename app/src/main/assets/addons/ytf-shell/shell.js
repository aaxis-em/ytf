(function () {
  const hide = [
    "ytm-upsell",
    "ytm-mealbar-promo-renderer",
    "ytm-app-promo-renderer",
    "ytm-open-app-button",
    ".open-app-button",
    "ytm-upsell-dialog-renderer",
    "ytm-feed-filter-chip-bar-renderer",
    "#filter-chip-bar",
  ];

  let lastSignedIn = null;
  let lastOverlay = null;
  let scrubTimer = 0;
  let loadingMore = false;
  let keepAlive = false;
  let userPaused = false;
  let miniMode = false;
  let appInForeground = true;

  function isContinuation(node) {
    return Boolean(
      node.closest &&
        node.closest("ytm-continuation-item-renderer, ytd-continuation-item-renderer"),
    );
  }

  function videoEl() {
    return document.querySelector("#movie_player video, ytm-player video, video");
  }

  function playerApi() {
    const player = document.getElementById("movie_player");
    return player && typeof player.playVideo === "function" ? player : null;
  }

  function isWatchPage() {
    return /\/watch|\/shorts\//.test(location.pathname);
  }

  function playerRoot() {
    return document.getElementById("movie_player") || document.querySelector(".html5-video-player, ytm-player");
  }

  function adPlaying() {
    const player = playerRoot();
    if (player && (player.classList.contains("ad-showing") || player.classList.contains("ad-interrupting"))) {
      return true;
    }
    const overlay = document.querySelector(".ytp-ad-player-overlay, .ytp-ad-preview-container, .ytm-ad-player-overlay");
    if (overlay && isShown(overlay)) return true;
    const skip = document.querySelector(
      ".ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button[aria-label*='Skip ad' i], button[aria-label*='Skip ads' i]",
    );
    return Boolean(skip && isShown(skip));
  }

  function pruneAdFields(value, depth) {
    if (!value || typeof value !== "object" || depth > 10) return;
    if (Array.isArray(value)) {
      for (let i = 0; i < value.length; i += 1) pruneAdFields(value[i], depth + 1);
      return;
    }
    ["adPlacements", "adSlots", "playerAds", "adBreakHeartbeatParams", "adPlacementsMetadata"].forEach((key) => {
      if (Object.prototype.hasOwnProperty.call(value, key)) {
        try {
          delete value[key];
        } catch (error) {
          // Some player objects lock these fields.
        }
      }
    });
    if (value.playerResponse) pruneAdFields(value.playerResponse, depth + 1);
    if (value.unserializedPrefetchData) pruneAdFields(value.unserializedPrefetchData, depth + 1);
  }

  function installPageAdGuard() {
    const page = window.wrappedJSObject;
    if (!page || typeof exportFunction !== "function") return;
    try {
      if (page.JSON && typeof page.JSON.parse === "function" && !page.JSON.__ytfAdGuard) {
        const originalParse = page.JSON.parse;
        exportFunction(
          function (text, reviver) {
            const parsed = originalParse.call(page.JSON, text, reviver);
            try {
              if (typeof text === "string" && /adPlacements|adSlots|playerAds|adBreakHeartbeatParams/.test(text)) {
                pruneAdFields(parsed, 0);
              }
            } catch (error) {
              // Keep the original player response if pruning fails.
            }
            return parsed;
          },
          page.JSON,
          { defineAs: "parse" },
        );
        page.JSON.__ytfAdGuard = true;
      }
    } catch (error) {
      // Page JSON may not be writable yet.
    }
    try {
      pruneAdFields(page.ytInitialPlayerResponse, 0);
      pruneAdFields(page.playerResponse, 0);
    } catch (error) {
      // Initial player data may not exist yet.
    }
  }

  function clickSkipAd() {
    const selectors = [
      ".ytp-ad-skip-button",
      ".ytp-ad-skip-button-modern",
      ".ytp-skip-ad-button",
      ".ytp-ad-skip-button-container button",
      "button.ytp-ad-skip-button-modern",
      ".videoAdUiSkipButton",
      ".ytm-skip-ad-button",
      "button[aria-label*='Skip ad' i]",
      "button[aria-label*='Skip ads' i]",
      "button[aria-label*='Skip Ad' i]",
      ".ytp-ad-overlay-close-button",
      ".ytp-ad-overlay-close-container",
    ];
    for (const selector of selectors) {
      const button = document.querySelector(selector);
      if (button && isShown(button)) {
        button.click();
        return true;
      }
    }
    return false;
  }

  function hideAdNodes() {
    const selectors = [
      "ad-slot-renderer",
      "ytm-promoted-sparkles-web-renderer",
      "ytm-promoted-video-renderer",
      "ytm-companion-ad-renderer",
      "ytm-companion-slot",
      "ytm-search-pyv-renderer",
      "ytm-banner-promo-renderer",
      "ytm-paid-content-overlay-renderer",
      "ytm-ad-slot-renderer",
      "ytm-rich-item-renderer:has(ad-slot-renderer)",
      "ytm-item-section-renderer:has(ad-slot-renderer)",
      "ytm-item-section-renderer:has(ytm-promoted-video-renderer)",
      "ytm-item-section-renderer:has(ytm-promoted-sparkles-web-renderer)",
      ".ytp-ad-module",
      ".ytp-ad-overlay-container",
      ".ytp-ad-player-overlay",
      ".ytp-ad-preview-container",
      ".video-ads",
      "#player-ads",
      "#masthead-ad",
      "ytd-ad-slot-renderer",
      "ytd-in-feed-ad-layout-renderer",
      "ytd-display-ad-renderer",
      "ytd-promoted-sparkles-web-renderer",
      "ytd-banner-promo-renderer",
    ];
    selectors.forEach((selector) => {
      document.querySelectorAll(selector).forEach((node) => {
        if (isContinuation(node)) return;
        node.style.setProperty("display", "none", "important");
        node.style.setProperty("visibility", "hidden", "important");
        node.style.setProperty("height", "0", "important");
        node.style.setProperty("max-height", "0", "important");
        node.style.setProperty("overflow", "hidden", "important");
        node.style.setProperty("pointer-events", "none", "important");
      });
    });
    document.querySelectorAll("ytm-popup-container, ytm-upsell-dialog-renderer, tp-yt-paper-dialog, ytm-mealbar-promo-renderer").forEach((node) => {
      const text = (node.textContent || "").toLowerCase();
      if (
        text.includes("ad blocker") ||
        text.includes("adblock") ||
        text.includes("youtube premium") ||
        text.includes("no interruptions") ||
        text.includes("try 1 month")
      ) {
        node.style.setProperty("display", "none", "important");
      }
    });
  }

  let skippedAd = false;

  function restoreAfterAd() {
    if (!skippedAd || adPlaying()) return;
    skippedAd = false;
    const video = videoEl();
    if (video) {
      try {
        video.muted = false;
        video.playbackRate = 1;
      } catch (error) {
        // The content video may not be ready yet.
      }
    }
    const api = playerApi();
    if (api && typeof api.unMute === "function") {
      try {
        api.unMute();
      } catch (error) {
        // Player API may not be ready yet.
      }
    }
    if (api && typeof api.setPlaybackRate === "function") {
      try {
        api.setPlaybackRate(1);
      } catch (error) {
        // Player API may not be ready yet.
      }
    }
  }

  function skipAds() {
    installPageAdGuard();
    installPagePlaybackGuard();
    const playing = adPlaying();
    hideAdNodes();
    if (!playing) {
      restoreAfterAd();
      return false;
    }
    skippedAd = true;
    clickSkipAd();
    const video = videoEl();
    const api = playerApi();
    if (video) {
      try {
        video.muted = true;
        if (Number.isFinite(video.duration) && video.duration > 0) {
          video.currentTime = Math.max(0, video.duration - 0.05);
        } else {
          video.playbackRate = 16;
        }
      } catch (error) {
        // Some ad streams reject seeks.
      }
    }
    if (api && typeof api.seekTo === "function" && typeof api.getDuration === "function") {
      try {
        const duration = api.getDuration();
        if (duration > 0) api.seekTo(duration, true);
      } catch (error) {
        // Player API may not expose ad duration yet.
      }
    }
    clickSkipAd();
    return true;
  }

  function isMiniViewport() {
    const width = window.innerWidth;
    const height = window.innerHeight;
    if (width <= 0 || height <= 0) return false;
    // Full watch pages are tall. The in-app mini player is a small square.
    return width <= 420 && height <= 420 && Math.abs(width - height) <= 48;
  }

  function shouldUseMiniLayout() {
    return isWatchPage() && (miniMode || isMiniViewport());
  }

  function shouldHoldPlayback() {
    if (adPlaying() || userPaused) return false;
    return keepAlive || shouldUseMiniLayout() || isWatchPage() || !appInForeground;
  }

  function reportUserPaused(paused) {
    userPaused = Boolean(paused);
    try {
      browser.runtime.sendMessage({ type: "playback", userPaused: userPaused });
    } catch (error) {
      // Native bridge may still be starting.
    }
  }

  function installPagePlaybackGuard() {
    const page = window.wrappedJSObject;
    if (!page || typeof exportFunction !== "function") return;
    try {
      const mediaProto = page.HTMLMediaElement && page.HTMLMediaElement.prototype;
      if (mediaProto && !mediaProto.__ytfPauseGuard) {
        const originalPause = mediaProto.pause;
        exportFunction(
          function () {
            if (!adPlaying() && shouldHoldPlayback() && isWatchPage()) return;
            return originalPause.apply(this, arguments);
          },
          mediaProto,
          { defineAs: "pause" },
        );
        mediaProto.__ytfPauseGuard = true;
      }
    } catch (error) {
      // Page media methods may not be writable yet.
    }
    try {
      const doc = page.document;
      if (doc && !doc.__ytfVisibilityGuard) {
        const hiddenDesc =
          Object.getOwnPropertyDescriptor(page.Document.prototype, "hidden") ||
          Object.getOwnPropertyDescriptor(Document.prototype, "hidden");
        const stateDesc =
          Object.getOwnPropertyDescriptor(page.Document.prototype, "visibilityState") ||
          Object.getOwnPropertyDescriptor(Document.prototype, "visibilityState");
        Object.defineProperty(doc, "hidden", {
          configurable: true,
          get: exportFunction(function () {
            if (spoofVisible()) return false;
            return hiddenDesc && hiddenDesc.get ? hiddenDesc.get.call(doc) : false;
          }),
        });
        Object.defineProperty(doc, "visibilityState", {
          configurable: true,
          get: exportFunction(function () {
            if (spoofVisible()) return "visible";
            return stateDesc && stateDesc.get ? stateDesc.get.call(doc) : "visible";
          }),
        });
        doc.__ytfVisibilityGuard = true;
      }
    } catch (error) {
      // Some pages lock visibility properties.
    }
    try {
      const player = page.document && page.document.getElementById("movie_player");
      if (player && typeof player.pauseVideo === "function" && !player.__ytfPatched) {
        const originalPauseVideo = player.pauseVideo;
        exportFunction(
          function () {
            if (shouldHoldPlayback() && !userPaused) return;
            return originalPauseVideo.call(player);
          },
          player,
          { defineAs: "pauseVideo" },
        );
        player.__ytfPatched = true;
      }
    } catch (error) {
      // Player API may not be ready yet.
    }
  }

  function spoofVisible() {
    return !appInForeground && shouldHoldPlayback();
  }

  function isShown(node) {
    if (!node) return false;
    const style = window.getComputedStyle(node);
    if (style.display === "none" || style.visibility === "hidden" || Number(style.opacity) === 0) return false;
    const rect = node.getBoundingClientRect();
    return rect.width > 12 && rect.height > 12;
  }

  function overlayOpen() {
    const sheet = document.querySelector("bottom-sheet-container");
    if (sheet && sheet.childElementCount > 0 && isShown(sheet)) return true;
    const bodyMenu = document.querySelector("body > #menu");
    if (isShown(bodyMenu)) return true;
    const sheetRenderer = document.querySelector("ytm-bottom-sheet-renderer, ytm-menu-popup-renderer");
    if (isShown(sheetRenderer)) return true;
    const settings = document.querySelector(".ytp-settings-menu");
    if (settings && settings.getAttribute("aria-hidden") !== "true" && isShown(settings)) return true;
    return false;
  }

  function reportOverlay() {
    const open = overlayOpen();
    if (open === lastOverlay) return;
    lastOverlay = open;
    try {
      browser.runtime.sendMessage({ type: "overlay", open: open });
    } catch (error) {
      // Background page may still be starting.
    }
  }

  function closeOverlay() {
    const sheet = document.querySelector("bottom-sheet-container");
    if (sheet && sheet.childElementCount > 0) {
      const close = sheet.querySelector(
        'button[aria-label*="Close" i], button[aria-label*="Dismiss" i], button[aria-label*="Back" i], .close-button, .close',
      );
      if (close) close.click();
      else sheet.dispatchEvent(new MouseEvent("click", { bubbles: true }));
      document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      return true;
    }
    const bodyMenu = document.querySelector("body > #menu");
    if (bodyMenu) {
      const close = bodyMenu.querySelector("button, [aria-label*='Close' i], [aria-label*='Back' i]");
      if (close) close.click();
      else bodyMenu.remove();
      return true;
    }
    const settings = document.querySelector(".ytp-settings-menu");
    if (settings && settings.getAttribute("aria-hidden") !== "true" && settings.offsetParent !== null) {
      const button = document.querySelector(".ytp-settings-button, button.player-settings-icon");
      if (button) button.click();
      else settings.setAttribute("aria-hidden", "true");
      return true;
    }
    const popup = document.querySelector("ytm-bottom-sheet-renderer, ytm-menu-popup-renderer, ytm-popup-container");
    if (popup) {
      const close = popup.querySelector("button, [aria-label*='Close' i]");
      if (close) close.click();
      document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      return true;
    }
    return false;
  }

  function patchPlayerPause() {
    const api = playerApi();
    if (!api || api.__ytfPatched) return;
    api.__ytfPatched = true;
    if (typeof api.pauseVideo === "function") {
      const pauseVideo = api.pauseVideo.bind(api);
      api.pauseVideo = function () {
        if (shouldHoldPlayback() && !userPaused) return;
        return pauseVideo();
      };
    }
  }

  function restoreVideoSurface() {
    appInForeground = true;
    window.dispatchEvent(new Event("resize"));
    try {
      document.dispatchEvent(new Event("visibilitychange"));
    } catch (error) {
      // Some pages lock visibility events.
    }
    const video = videoEl();
    const api = playerApi();
    if (api && typeof api.getCurrentTime === "function" && video && video.videoWidth === 0) {
      try {
        const time = api.getCurrentTime();
        if (time > 0) api.seekTo(time, true);
      } catch (error) {
        // Player API may not be ready yet.
      }
    }
    if (!video) {
      if (!userPaused) resumeAfterRestore();
      return;
    }
    const time = video.currentTime;
    video.style.setProperty("opacity", "0.99", "important");
    window.requestAnimationFrame(() => {
      video.style.removeProperty("opacity");
      if (time > 0 && Math.abs(video.currentTime - time) > 0.4) {
        try {
          video.currentTime = time;
        } catch (error) {
          // Some streams reject seeks while restoring.
        }
      }
      if (!userPaused) resumeAfterRestore();
    });
  }

  function resumeAfterRestore() {
    if (userPaused || adPlaying() || !isWatchPage()) return;
    const api = playerApi();
    const video = videoEl();
    if (api) {
      try {
        api.playVideo();
      } catch (error) {
        // Player API may not be ready yet.
      }
    }
    if (video && video.paused) {
      const play = video.play();
      if (play && typeof play.catch === "function") play.catch(() => {});
    }
  }

  function playerState() {
    const api = playerApi();
    if (!api || typeof api.getPlayerState !== "function") return null;
    try {
      return api.getPlayerState();
    } catch (error) {
      return null;
    }
  }

  function resumeIfNeeded() {
    if (userPaused) return;
    if (skipAds()) return;
    if (!shouldHoldPlayback()) return;
    patchPlayerPause();
    const video = videoEl();
    if (video && video.ended) return;
    const state = playerState();
    // 1 = playing, 3 = buffering. Calling play again here makes the mini player hitch.
    if (state === 1 || state === 3) return;
    if (video && !video.paused && video.readyState >= 2) return;
    const api = playerApi();
    if (api) {
      try {
        api.playVideo();
      } catch (error) {
        // Player API may not be ready yet.
      }
    }
    if (video && video.paused) {
      const play = video.play();
      if (play && typeof play.catch === "function") play.catch(() => {});
    }
  }

  function walkRoots(root, visit) {
    visit(root);
    const nodes = root.querySelectorAll ? root.querySelectorAll("*") : [];
    nodes.forEach((node) => {
      if (node.shadowRoot) walkRoots(node.shadowRoot, visit);
    });
  }

  function hideLoaders() {
    walkRoots(document, (root) => {
      if (!root.querySelectorAll) return;
      root.querySelectorAll(".ytp-spinner, .ytp-spinner-container, .ytp-spinner-svg, ytm-spinning-logo-renderer, ytm-activity-indicator, .player-spinner, .spinner").forEach((node) => {
        node.style.setProperty("display", "none", "important");
        node.style.setProperty("visibility", "hidden", "important");
        node.style.setProperty("opacity", "0", "important");
      });
    });
  }

  function applyMiniLayout() {
    const mini = shouldUseMiniLayout();
    document.documentElement.classList.toggle("ytf-mini", mini);
    hideLoaders();
    if (!mini) return;
    const video = videoEl();
    if (video) {
      video.setAttribute("playsinline", "true");
      video.style.setProperty("object-fit", "cover", "important");
      video.style.setProperty("width", "100%", "important");
      video.style.setProperty("height", "100%", "important");
    }
    walkRoots(document, (root) => {
      if (!root.querySelectorAll) return;
      root.querySelectorAll(".ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, .ytp-chrome-controls, .ytp-progress-bar-container, .ytp-spinner, .ytp-spinner-container").forEach((node) => {
        node.style.setProperty("display", "none", "important");
      });
    });
    resumeIfNeeded();
  }

  function holdPlaybackBriefly() {
    let ticks = 0;
    const timer = window.setInterval(() => {
      resumeIfNeeded();
      ticks += 1;
      if (ticks >= 16 || userPaused || !shouldHoldPlayback()) {
        window.clearInterval(timer);
      }
    }, 150);
  }

  function scrub() {
    hide.forEach((selector) => {
      document.querySelectorAll(selector).forEach((node) => {
        if (isContinuation(node)) return;
        node.style.setProperty("display", "none", "important");
      });
    });
    document.querySelectorAll("ytm-continuation-item-renderer, ytd-continuation-item-renderer").forEach((node) => {
      node.style.removeProperty("display");
      node.style.setProperty("min-height", "72px", "important");
      node.style.setProperty("visibility", "visible", "important");
      node.style.setProperty("opacity", "1", "important");
    });
    document.querySelectorAll('a[href*="play.google.com/store"]').forEach((node) => {
      const block = node.closest("ytm-mealbar-promo-renderer, ytm-upsell, ytm-app-promo-renderer");
      if (block) block.remove();
    });
    document.querySelectorAll("ytm-upsell-dialog-renderer, tp-yt-paper-dialog, ytm-popup-container").forEach((node) => {
      const text = (node.textContent || "").toLowerCase();
      if (text.includes("youtube premium") || text.includes("no interruptions") || text.includes("try 1 month")) {
        node.remove();
      }
    });
    reportAuth();
    reportOverlay();
    applyMiniLayout();
    hideLoaders();
    skipAds();
    resumeIfNeeded();
  }

  function scheduleScrub() {
    if (scrubTimer) return;
    scrubTimer = window.setTimeout(() => {
      scrubTimer = 0;
      scrub();
    }, 180);
  }

  function detectSignedIn() {
    try {
      const cfg = window.ytcfg;
      if (cfg && typeof cfg.get === "function") {
        const value = cfg.get("LOGGED_IN");
        if (typeof value === "boolean") return value;
      }
      if (cfg && cfg.data_ && typeof cfg.data_.LOGGED_IN === "boolean") {
        return cfg.data_.LOGGED_IN;
      }
    } catch (error) {
      // YouTube config is not ready yet.
    }

    if (document.querySelector("ytm-profile-icon, img.yt-core-image--fill-parent-height, button[aria-label*='Account'], a[href='/feed/library'] img")) {
      const signInLink = document.querySelector('a[href*="ServiceLogin"], a[href*="accounts.google.com/ServiceLogin"]');
      if (!signInLink) return true;
    }

    const signIn = Array.from(document.querySelectorAll("a, button, yt-button-shape")).some((node) => {
      const text = (node.textContent || "").trim().toLowerCase();
      const href = node.getAttribute("href") || "";
      return text === "sign in" || href.includes("ServiceLogin");
    });
    if (signIn) return false;

    if (document.querySelector("ytm-pivot-bar-renderer img, ytm-profile-icon")) return true;
    return null;
  }

  function reportAuth() {
    const signedIn = detectSignedIn();
    if (signedIn === null || signedIn === lastSignedIn) return;
    lastSignedIn = signedIn;
    try {
      browser.runtime.sendMessage({ type: "auth", signedIn: signedIn });
    } catch (error) {
      // Background page may still be starting.
    }
  }

  function pathOf(url) {
    try {
      const parsed = new URL(url, location.origin);
      return parsed.pathname + parsed.search;
    } catch (error) {
      return url;
    }
  }

  function visibleClick(node) {
    if (!node) return false;
    node.click();
    return true;
  }

  function clickHref(href) {
    const wanted = pathOf(href);
    const links = Array.from(document.querySelectorAll("a[href]"));
    const match = links.find((node) => pathOf(node.getAttribute("href") || "") === wanted);
    return visibleClick(match);
  }

  function clickHome() {
    const selectors = [
      'ytm-pivot-bar-renderer a[href="/"]',
      'ytm-pivot-bar-item-renderer a[href="/"]',
      'a[title="Home"]',
      'a[aria-label="Home"]',
      'ytm-pivot-bar-renderer a[href^="/?"]',
    ];
    for (const selector of selectors) {
      if (visibleClick(document.querySelector(selector))) return true;
    }
    return clickHref("/");
  }

  function navigateInPage(url) {
    const path = pathOf(url);
    if (path === "/" || path === "") return clickHome();
    if (path.indexOf("/shorts") === 0) {
      return (
        visibleClick(document.querySelector('ytm-pivot-bar-renderer a[href^="/shorts"], a[title="Shorts"], a[aria-label="Shorts"]')) ||
        clickHref(path)
      );
    }
    if (path.indexOf("/feed/library") === 0 || path.indexOf("/feed/you") === 0) {
      return (
        visibleClick(
          document.querySelector(
            'ytm-pivot-bar-renderer a[href*="/feed/library"], ytm-pivot-bar-renderer a[href*="/feed/you"], a[title="You"], a[aria-label="You"]',
          ),
        ) || clickHref(path)
      );
    }
    return clickHref(path) || clickHref(url);
  }

  function maybeLoadMore() {
    if (loadingMore) return;
    const continuation = document.querySelector("ytm-continuation-item-renderer, ytd-continuation-item-renderer");
    if (!continuation) return;
    const rect = continuation.getBoundingClientRect();
    if (rect.top > window.innerHeight + 360) return;
    const button = continuation.querySelector("button");
    if (!button) return;
    loadingMore = true;
    button.click();
    window.setTimeout(() => {
      loadingMore = false;
    }, 800);
  }

  function applyKeepAlive(enabled) {
    keepAlive = Boolean(enabled);
    document.documentElement.classList.toggle("ytf-keepalive", keepAlive);
    if (keepAlive) {
      resumeIfNeeded();
      holdPlaybackBriefly();
    }
  }

  try {
    const nativePause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function () {
      if (adPlaying()) return nativePause.apply(this, arguments);
      if (shouldHoldPlayback() && !userPaused && isWatchPage()) return;
      return nativePause.apply(this, arguments);
    };
  } catch (error) {
    // Keep the original pause method if the page locks it.
  }

  try {
    Object.defineProperty(document, "hidden", {
      configurable: true,
      get: function () {
        return spoofVisible() ? false : Document.prototype.hidden;
      },
    });
    Object.defineProperty(document, "visibilityState", {
      configurable: true,
      get: function () {
        return spoofVisible() ? "visible" : Document.prototype.visibilityState;
      },
    });
  } catch (error) {
    // Some pages lock visibility properties.
  }

  document.addEventListener(
    "visibilitychange",
    (event) => {
      if (!spoofVisible()) return;
      event.stopImmediatePropagation();
      resumeIfNeeded();
    },
    true,
  );

  document.addEventListener(
    "pause",
    (event) => {
      if (adPlaying() || skipAds()) return;
      if (!shouldHoldPlayback()) return;
      if (userPaused) return;
      const video = event.target;
      if (video && video.tagName === "VIDEO") {
        resumeIfNeeded();
        window.setTimeout(resumeIfNeeded, 0);
      }
    },
    true,
  );

  window.addEventListener("resize", () => {
    applyMiniLayout();
    if (shouldHoldPlayback()) resumeIfNeeded();
  });

  window.addEventListener("pagehide", () => {
    if (shouldHoldPlayback()) {
      resumeIfNeeded();
      holdPlaybackBriefly();
    }
  });

  document.addEventListener(
    "play",
    (event) => {
      const video = event.target;
      if (video && video.tagName === "VIDEO" && isWatchPage()) {
        reportUserPaused(false);
      }
    },
    true,
  );

  document.addEventListener(
    "click",
    (event) => {
      const target = event.target;
      if (!target || !target.closest) return;
      if (target.closest(".ytp-play-button, .ytp-pause-overlay, button[aria-label*='Pause' i], button[aria-label*='Play' i]")) {
        const video = videoEl();
        reportUserPaused(Boolean(video && !video.paused));
      }
    },
    true,
  );

  try {
    const port = browser.runtime.connectNative("browser");
    port.onMessage.addListener((message) => {
      if (!message) return;
      if (message.action === "mini") {
        miniMode = Boolean(message.enabled) && isWatchPage();
        applyMiniLayout();
        if (miniMode) {
          reportUserPaused(false);
          resumeIfNeeded();
        }
        port.postMessage({ type: "mini-result", handled: true });
        return;
      }
      if (message.action === "keepalive") {
        applyKeepAlive(message.enabled);
        port.postMessage({ type: "keepalive-result", handled: true });
        return;
      }
      if (message.action === "background") {
        appInForeground = false;
        if (shouldHoldPlayback()) {
          resumeIfNeeded();
          holdPlaybackBriefly();
        }
        port.postMessage({ type: "background-result", handled: true });
        return;
      }
      if (message.action === "foreground") {
        restoreVideoSurface();
        if (!userPaused) resumeAfterRestore();
        port.postMessage({ type: "foreground-result", handled: true });
        return;
      }
      if (message.action === "play") {
        reportUserPaused(false);
        resumeAfterRestore();
        resumeIfNeeded();
        return;
      }
      if (message.action === "pause") {
        reportUserPaused(true);
        const video = videoEl();
        if (video) HTMLMediaElement.prototype.pause.call(video);
        const api = playerApi();
        if (api && typeof api.pauseVideo === "function") {
          try {
            api.pauseVideo();
          } catch (error) {
            // Player API may not be ready yet.
          }
        }
        return;
      }
      if (message.action === "back") {
        const handled = closeOverlay();
        port.postMessage({ type: "back-result", handled: handled });
        return;
      }
      if (message.action !== "navigate" || !message.url) return;
      const handled = navigateInPage(message.url);
      port.postMessage({ type: "navigate-result", handled: handled, url: message.url });
    });
  } catch (error) {
    // Native port is available only with GeckoView addon permissions.
  }

  installPageAdGuard();
  installPagePlaybackGuard();
  patchPlayerPause();
  applyMiniLayout();
  scrub();
  const observer = new MutationObserver(scheduleScrub);
  observer.observe(document.documentElement, { childList: true, subtree: true });
  window.addEventListener("scroll", maybeLoadMore, { passive: true, capture: true });
  window.setInterval(reportAuth, 4000);
  window.setInterval(reportOverlay, 800);
  window.setInterval(skipAds, 250);
})();
