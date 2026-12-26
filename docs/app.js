(() => {
  const photos = [
    {
      title: "Golden Hour Coast",
      bg: "radial-gradient(circle at 75% 28%, #f7d08a 0%, #d47d51 35%, #5b4b68 72%, #232d42 100%)",
    },
    {
      title: "Alpine Morning Lake",
      bg: "linear-gradient(160deg, #98c5d9 0%, #4b7d99 45%, #2f524f 78%, #1c2c2b 100%)",
    },
    {
      title: "Autumn Forest Trail",
      bg: "radial-gradient(circle at 30% 25%, #e8b054 0%, #b5542c 45%, #5e2c21 82%, #2b1815 100%)",
    },
    {
      title: "Desert Dusk",
      bg: "linear-gradient(155deg, #f2b788 0%, #c96c6b 42%, #593d5d 76%, #241e33 100%)",
    },
  ];

  const brightnessSteps = [28, 45, 62, 78, 92, 100];

  let mode = "photos"; // "photos" | "control" | "sleep"
  let photoIndex = 0;
  let brightnessIndex = 4;
  let menuIndex = 0;
  let arrowTimer = null;
  let lightTimer = null;
  let toastTimer = null;

  const screen = document.getElementById("simScreen");
  const photoView = document.getElementById("simPhotoView");
  const photoArt = document.getElementById("simPhotoArt");
  const photoCaption = document.getElementById("simPhotoCaption");
  const photoCount = document.getElementById("simPhotoCount");
  const brightnessToast = document.getElementById("simBrightnessToast");
  const settingsView = document.getElementById("simSettingsView");
  const sleepView = document.getElementById("simSleepView");
  const arrow = document.getElementById("simArrow");
  const bezelKeys = document.getElementById("simBezelKeys");
  const statusDot = document.getElementById("simStatusDot");
  const statusLabel = document.getElementById("simStatusLabel");
  const feedback = document.getElementById("simFeedback");
  const menuItems = Array.from(document.querySelectorAll(".sim-menu-item"));

  if (!screen) return;

  function lightKeys(persistent) {
    clearTimeout(lightTimer);
    bezelKeys.classList.add("is-lit");
    if (!persistent) {
      lightTimer = setTimeout(() => {
        if (mode !== "control") bezelKeys.classList.remove("is-lit");
      }, 2400);
    }
  }

  function showArrow(glyph) {
    clearTimeout(arrowTimer);
    arrow.textContent = glyph;
    arrow.classList.add("is-visible");
    arrowTimer = setTimeout(() => {
      arrow.classList.remove("is-visible");
    }, 650);
  }

  function showToast(text) {
    clearTimeout(toastTimer);
    brightnessToast.textContent = text;
    brightnessToast.classList.add("is-visible");
    toastTimer = setTimeout(() => {
      brightnessToast.classList.remove("is-visible");
    }, 1200);
  }

  function renderPhoto() {
    const item = photos[photoIndex];
    photoArt.style.background = item.bg;
    photoCaption.firstElementChild.textContent = item.title;
    photoCount.textContent = `${photoIndex + 1} / ${photos.length}`;
    const pct = brightnessSteps[brightnessIndex];
    screen.style.filter = mode === "sleep" ? "none" : `brightness(${0.5 + (pct / 100) * 0.55})`;
  }

  function renderMenu() {
    menuItems.forEach((el, idx) => {
      el.classList.toggle("is-focused", idx === menuIndex);
    });
  }

  function setMode(nextMode, message) {
    mode = nextMode;
    screen.dataset.mode = nextMode;
    photoView.hidden = nextMode !== "photos";
    settingsView.hidden = nextMode !== "control";
    sleepView.hidden = nextMode !== "sleep";

    statusDot.className = "status-dot";
    if (nextMode === "control") {
      statusDot.classList.add("is-control");
      statusLabel.textContent = "Control Mode (Blue Border)";
      lightKeys(true);
    } else if (nextMode === "sleep") {
      statusDot.classList.add("is-sleep");
      statusLabel.textContent = "Asleep";
      bezelKeys.classList.remove("is-lit");
    } else {
      statusLabel.textContent = "Photo View";
      lightKeys(false);
    }

    if (message) feedback.textContent = message;
    renderPhoto();
    renderMenu();
  }

  function handleAction(action) {
    if (action === "reach") {
      if (mode === "sleep") {
        setMode("photos", "Reach to wake detected — screen softly woke right back into your photos.");
      } else {
        feedback.textContent = "Reach to wake activates while the screen is asleep. Try 'Hold (Sleep)' first!";
      }
      return;
    }

    if (action === "hold-star") {
      setMode("sleep", "Held ★ for 1 second — screen is asleep. Tap ★ or click 'Reach Near' to wake it.");
      return;
    }

    if (action === "double-star") {
      if (mode === "control") {
        setMode("photos", "Exited Control Mode — back to your photos.");
      } else {
        setMode("control", "Double-tapped ★ — blue border is on! Swipe ↑/↓ to highlight, + to toggle, ★ to return to photos.");
      }
      return;
    }

    if (action === "star") {
      if (mode === "sleep") {
        setMode("photos", "Tapped ★ — woke the frame straight into your photos.");
      } else if (mode === "control") {
        setMode("photos", "Tapped ★ — left Control Mode and returned to your photos.");
      } else {
        lightKeys(false);
        feedback.textContent = "Tapped ★ — brings your photo slideshow to the front.";
      }
      return;
    }

    if (mode === "sleep") {
      feedback.textContent = "Swipes don't run while asleep — tap ★ or hold your hand near the sensor to wake.";
      return;
    }

    if (mode === "photos") {
      lightKeys(false);
      if (action === "right") {
        photoIndex = (photoIndex + 1) % photos.length;
        renderPhoto();
        showArrow("→");
        feedback.textContent = `Swiped right — showing "${photos[photoIndex].title}".`;
      } else if (action === "left") {
        photoIndex = (photoIndex - 1 + photos.length) % photos.length;
        renderPhoto();
        showArrow("←");
        feedback.textContent = `Swiped left — showing "${photos[photoIndex].title}".`;
      } else if (action === "up") {
        brightnessIndex = Math.min(brightnessSteps.length - 1, brightnessIndex + 1);
        renderPhoto();
        showArrow("↑");
        showToast(`Brightness ${brightnessSteps[brightnessIndex]}%`);
        feedback.textContent = `Swiped up — brightness nudged up to ${brightnessSteps[brightnessIndex]}%.`;
      } else if (action === "down") {
        brightnessIndex = Math.max(0, brightnessIndex - 1);
        renderPhoto();
        showArrow("↓");
        showToast(`Brightness ${brightnessSteps[brightnessIndex]}%`);
        feedback.textContent = `Swiped down — brightness nudged down to ${brightnessSteps[brightnessIndex]}%.`;
      } else if (action === "plus") {
        showToast("Volume +");
        feedback.textContent = "Tapped + — turned volume up (in Control Mode, + selects items).";
      } else if (action === "minus") {
        showToast("Volume −");
        feedback.textContent = "Tapped − — turned volume down (in Control Mode, − goes back).";
      }
      return;
    }

    // Control Mode
    if (action === "down") {
      menuIndex = (menuIndex + 1) % menuItems.length;
      renderMenu();
      showArrow("↓");
      feedback.textContent = `Highlighted "${menuItems[menuIndex].firstElementChild.textContent}".`;
    } else if (action === "up") {
      menuIndex = (menuIndex - 1 + menuItems.length) % menuItems.length;
      renderMenu();
      showArrow("↑");
      feedback.textContent = `Highlighted "${menuItems[menuIndex].firstElementChild.textContent}".`;
    } else if (action === "left" || action === "right") {
      showArrow(action === "left" ? "←" : "→");
      feedback.textContent = "In Control Mode, left and right swipes move horizontally (like between hours and minutes).";
    } else if (action === "plus") {
      const current = menuItems[menuIndex];
      const next = current.dataset.on === "true" ? "false" : "true";
      current.dataset.on = next;
      feedback.textContent = `Tapped + — turned "${current.firstElementChild.textContent}" ${next === "true" ? "on" : "off"}.`;
    } else if (action === "minus") {
      setMode("photos", "Tapped − (Back) — closed settings and returned to photos.");
    }
  }

  document.querySelectorAll("[data-action]").forEach((btn) => {
    btn.addEventListener("click", () => handleAction(btn.dataset.action));
  });

  renderPhoto();
  renderMenu();
})();
