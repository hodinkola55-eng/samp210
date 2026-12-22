(function () {
  'use strict';

  const fillEl = document.getElementById('progressFill');
  const barEl = document.getElementById('progressBar');
  const textEl = document.getElementById('loadingText');

  let displayedProgress = 5;
  let targetProgress = 14;
  let rafId = null;
  let dotTimer = null;
  let baseText = 'Инициализация';
  let dotCount = 1;
  let lastTime = 0;

  function renderProgress(val) {
    const clamped = Math.max(0, Math.min(100, Number(val) || 0));
    displayedProgress = clamped;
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

  // Плавная синхронизированная полоса БЕЗ повторов по кругу.
  // Движется строго вперёд к реальной отметке от движка и ждёт сервер у 96%.
  function tick(now) {
    if (!lastTime) lastTime = now;
    const dt = Math.min((now - lastTime) / 1000, 0.1);
    lastTime = now;

    if (displayedProgress < targetProgress) {
      const gap = targetProgress - displayedProgress;
      const speed = Math.max(8, gap * 2.4);
      displayedProgress = Math.min(targetProgress, displayedProgress + speed * dt);
      renderProgress(displayedProgress);
    } else if (targetProgress < 96 && targetProgress >= 14) {
      // Очень мягкое подползание вперёд (до +4%, не выше 96%), пока движок грузит тяжёлый этап
      const softCap = Math.min(96, targetProgress + 4);
      if (displayedProgress < softCap) {
        displayedProgress = Math.min(softCap, displayedProgress + 0.55 * dt);
        renderProgress(displayedProgress);
      }
    }

    if (displayedProgress < 100 || targetProgress < 100) {
      rafId = requestAnimationFrame(tick);
    }
  }

  // Монотонный прогресс: никогда не откатывается назад и не перезапускается по кругу
  window.setProgress = function (percent, text) {
    const p = Math.max(0, Math.min(100, Number(percent) || 0));
    if (p > targetProgress) {
      targetProgress = p;
    }
    if (typeof text === 'string' && text.length > 0) {
      window.setLoadingText(text, p < 100);
    }
    if (!rafId) {
      lastTime = 0;
      rafId = requestAnimationFrame(tick);
    }
  };

  window.setLoadingText = function (text, animateDots) {
    baseText = String(text || '').replace(/\.+$/, '');
    if (animateDots === false) {
      clearInterval(dotTimer);
      textEl.textContent = baseText;
    } else {
      startDots();
    }
  };

  window.restartLoading = function () {
    if (rafId) cancelAnimationFrame(rafId);
    displayedProgress = 5;
    targetProgress = 14;
    baseText = 'Инициализация';
    lastTime = 0;
    renderProgress(displayedProgress);
    startDots();
    rafId = requestAnimationFrame(tick);
  };

  renderProgress(displayedProgress);
  startDots();
  rafId = requestAnimationFrame(tick);
})();
