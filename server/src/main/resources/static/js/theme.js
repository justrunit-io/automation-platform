/**
 * Dark / medium / light theme toggle. Preference stored in localStorage.
 */
(function () {
  var KEY = "automation-theme";
  var THEMES = ["dark", "medium", "light"];

  function normalize(t) {
    t = (t || "").toLowerCase();
    return THEMES.indexOf(t) >= 0 ? t : "dark";
  }

  function apply(theme, persist) {
    theme = normalize(theme);
    document.documentElement.setAttribute("data-theme", theme);
    if (persist !== false) {
      try {
        localStorage.setItem(KEY, theme);
      } catch (e) { /* ignore */ }
    }
    document.querySelectorAll("[data-theme-option]").forEach(function (btn) {
      var on = btn.getAttribute("data-theme-option") === theme;
      btn.classList.toggle("active", on);
      btn.setAttribute("aria-pressed", on ? "true" : "false");
    });
  }

  function current() {
    try {
      return normalize(localStorage.getItem(KEY) || "dark");
    } catch (e) {
      return "dark";
    }
  }

  // Apply ASAP to reduce flash (also run inline snippet in <head>)
  apply(current(), false);

  function wire() {
    document.querySelectorAll("[data-theme-option]").forEach(function (btn) {
      btn.addEventListener("click", function () {
        apply(btn.getAttribute("data-theme-option"), true);
      });
    });
    apply(current(), false);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", wire);
  } else {
    wire();
  }

  window.AutomationTheme = { apply: apply, current: current, themes: THEMES.slice() };
})();
