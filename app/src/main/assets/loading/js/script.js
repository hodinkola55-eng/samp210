(function () {
  'use strict';

  const fillEl = document.getElementById('progressFill');
  const barEl = document.getElementById('progressBar');
  const textEl = document.getElementById('loadingText');
  const screenEl = document.getElementById('loadingScreen');

  let progress = 0;
  let autoMode = true;
  let rafId = null;
  let dotTimer = null;
  let restartTimeout = null;
  let baseText = 'Loading';
  let dotCount = 3;

  function renderProgress(val) {
    const clamped = Math.max(0, Math.min(100, Number(val) || 0));
    progress = clamped;
    fillEl.style.width = clamped.toFixed(2) + '%';
    barEl.setAttribute('aria-valuenow', String(Math.round(clamped)));
  }

  function startDots() {
    clearInterval(dotTimer);
    textEl.textContent = baseText + '.'.repeat(dotCount);
    dotTimer = setInterval(function () {
      dotCount = (dotCount % 3) + 1;
      textEl.textContent = baseText + '.'.repeat(dotCount);
    }, 420);
  }

  // Плавная реалистичная загрузка 0% -> 100% с микропаузами подгрузки кэша
  let lastTime = 0;
  let pauseUntil = 0;

  function tick(now) {
    if (!autoMode) return;
    if (!lastTime) lastTime = now;
    const dt = Math.min((now - lastTime) / 1000, 0.1);
    lastTime = now;

    if (now >= pauseUntil) {
      let speed = 17;
      if (progress < 22) speed = 24;
      else if (progress < 62) speed = 16;
      else if (progress < 86) speed = 11.5;
      else speed = 21;

      progress += speed * dt;

      if (Math.random() < 0.014 && progress > 12 && progress < 92) {
        pauseUntil = now + 160 + Math.random() * 240;
      }

      if (progress >= 100) {
        renderProgress(100);
        restartTimeout = setTimeout(function () {
          if (!autoMode) return;
          progress = 0;
          lastTime = 0;
          pauseUntil = performance.now() + 220;
          renderProgress(0);
          rafId = requestAnimationFrame(tick);
        }, 1200);
        return;
      }

      renderProgress(progress);
    }

    rafId = requestAnimationFrame(tick);
  }

  // === API для интеграции в CRMP Mobile / Android WebView / CEF ===
  // Пример: window.setProgress(68)
  window.setProgress = function (percent) {
    autoMode = false;
    if (rafId) cancelAnimationFrame(rafId);
    if (restartTimeout) clearTimeout(restartTimeout);
    renderProgress(percent);
  };

  // Пример: window.setLoadingText('Загрузка кэша', true)
  window.setLoadingText = function (text, animateDots) {
    baseText = String(text).replace(/\.+$/, '');
    if (animateDots === false) {
      clearInterval(dotTimer);
      textEl.textContent = text;
    } else {
      startDots();
    }
  };

  // Перезапуск авто-загрузки с 0%
  window.restartLoading = function () {
    autoMode = true;
    if (rafId) cancelAnimationFrame(rafId);
    if (restartTimeout) clearTimeout(restartTimeout);
    progress = 0;
    lastTime = 0;
    pauseUntil = 0;
    renderProgress(0);
    startDots();
    rafId = requestAnimationFrame(tick);
  };

  // Тап/клик в демо-режиме перезапускает полосу с нуля
  screenEl.addEventListener('click', function () {
    if (autoMode) window.restartLoading();
  });

  // Двойной тап/клик — полноэкранный режим
  screenEl.addEventListener('dblclick', function () {
    if (!document.fullscreenElement) {
      document.documentElement.requestFullscreen && document.documentElement.requestFullscreen().catch(function () {});
    } else {
      document.exitFullscreen && document.exitFullscreen().catch(function () {});
    }
  });

  startDots();
  rafId = requestAnimationFrame(tick);
})();
