(function () {
    if (window.__catima && window.__catima.version === 1
            && typeof window.__catima.setMode === 'function'
            && typeof window.__catima.applyDisplay === 'function'
            && typeof window.__catima.watchKeep === 'function'
            && typeof window.__catima.stopWatching === 'function') {
        return;
    }
    var PROMPT_TAG = '__catima_prompt__';
    var mode = 'BROWSE';
    var hoverEl = null;
    var hiddenByPicker = [];
    var hiddenByDisplay = [];
    var markedByDisplay = [];
    var watchTimer = null;

    function promptNative(payload) {
        try {
            return window.prompt(PROMPT_TAG, JSON.stringify(payload));
        } catch (e) {
            return null;
        }
    }

    function ensureStyle() {
        if (document.getElementById('__catima_style')) {
            return;
        }
        var style = document.createElement('style');
        style.id = '__catima_style';
        style.textContent = '[data-catima-hover]{outline:2px solid #ff9800 !important;outline-offset:-2px !important;}';
        var parent = document.head || document.documentElement;
        if (parent) {
            parent.appendChild(style);
        }
    }

    function isPickerMode() {
        return mode === 'PICK_KEEP' || mode === 'PICK_BLOCK';
    }

    function clearHover() {
        if (hoverEl) {
            try {
                hoverEl.removeAttribute('data-catima-hover');
            } catch (e) {
                // Ignore elements that no longer accept attributes.
            }
            hoverEl = null;
        }
    }

    function setHover(el) {
        if (!el || el.nodeType !== 1 || el === document.body || el === document.documentElement) {
            return;
        }
        if (hoverEl === el) {
            return;
        }
        clearHover();
        hoverEl = el;
        try {
            hoverEl.setAttribute('data-catima-hover', '1');
        } catch (e) {
            hoverEl = null;
        }
    }

    function restoreHidden(list) {
        for (var i = list.length - 1; i >= 0; i--) {
            var item = list[i];
            try {
                if (item.display) {
                    item.el.style.setProperty('display', item.display, item.priority || '');
                } else {
                    item.el.style.removeProperty('display');
                }
            } catch (e) {
                // Ignore detached elements.
            }
        }
        list.length = 0;
    }

    function trackHide(el, list) {
        if (!el || el.nodeType !== 1) {
            return;
        }
        for (var i = 0; i < list.length; i++) {
            if (list[i].el === el) {
                return;
            }
        }
        list.push({
            el: el,
            display: el.style.getPropertyValue('display'),
            priority: el.style.getPropertyPriority('display')
        });
        el.style.setProperty('display', 'none', 'important');
    }

    function selectorFor(el) {
        if (!el || el.nodeType !== 1 || el === document.body || el === document.documentElement) {
            return null;
        }
        var parts = [];
        var node = el;
        while (node && node !== document.body) {
            if (node.nodeType !== 1) {
                return null;
            }
            var tag = (node.tagName || '').toLowerCase();
            if (!tag || tag === 'html' || tag === 'body') {
                return null;
            }
            var parent = node.parentElement;
            if (!parent) {
                return null;
            }
            var index = 0;
            for (var i = 0; i < parent.children.length; i++) {
                var sibling = parent.children[i];
                if (sibling.tagName === node.tagName) {
                    if (sibling === node) {
                        index++;
                        break;
                    }
                    index++;
                }
            }
            if (index === 0) {
                return null;
            }
            parts.unshift(tag + ':nth-of-type(' + index + ')');
            node = parent;
        }
        if (node !== document.body || parts.length === 0) {
            return null;
        }
        return 'body > ' + parts.join(' > ');
    }

    function markElement(el) {
        if (!el || el.nodeType !== 1) {
            return;
        }
        if (el.getAttribute('data-catima-marked') !== '1') {
            el.setAttribute('data-catima-marked', '1');
            markedByDisplay.push(el);
        }
    }

    function markKeepElement(el) {
        var node = el;
        while (node && node.nodeType === 1) {
            markElement(node);
            if (node === document.body) {
                break;
            }
            node = node.parentElement;
        }
        var descendants = el.getElementsByTagName('*');
        for (var i = 0; i < descendants.length; i++) {
            markElement(descendants[i]);
        }
    }

    function applyDisplay(data) {
        restoreHidden(hiddenByDisplay);
        for (var i = 0; i < markedByDisplay.length; i++) {
            try {
                markedByDisplay[i].removeAttribute('data-catima-marked');
            } catch (e) {
                // Ignore detached elements.
            }
        }
        markedByDisplay.length = 0;

        var keepSelectors = (data && data.keep) ? data.keep : [];
        var blockSelectors = (data && data.block) ? data.block : [];
        var keepElements = [];
        for (var k = 0; k < keepSelectors.length; k++) {
            try {
                var matches = document.querySelectorAll(keepSelectors[k]);
                for (var m = 0; m < matches.length; m++) {
                    if (keepElements.indexOf(matches[m]) < 0) {
                        keepElements.push(matches[m]);
                    }
                }
            } catch (e) {
                // Invalid selectors are rejected by native; ignore here too.
            }
        }
        if (keepSelectors.length > 0 && keepElements.length === 0) {
            promptNative({type: 'missing'});
            return;
        }
        for (var a = 0; a < keepElements.length; a++) {
            markKeepElement(keepElements[a]);
        }
        var markedSnapshot = markedByDisplay.slice();
        for (var b = 0; b < markedSnapshot.length; b++) {
            var children = markedSnapshot[b].children;
            if (!children) {
                continue;
            }
            for (var c = 0; c < children.length; c++) {
                if (children[c].getAttribute('data-catima-marked') !== '1') {
                    trackHide(children[c], hiddenByDisplay);
                }
            }
        }
        for (var s = 0; s < blockSelectors.length; s++) {
            try {
                var blocked = document.querySelectorAll(blockSelectors[s]);
                for (var t = 0; t < blocked.length; t++) {
                    trackHide(blocked[t], hiddenByDisplay);
                }
            } catch (e) {
                // Ignore invalid selectors.
            }
        }
    }

    function setMode(data) {
        var newMode = (data && typeof data === 'object') ? data.mode : data;
        if (newMode !== 'BROWSE' && newMode !== 'PICK_KEEP'
                && newMode !== 'PICK_BLOCK' && newMode !== 'DISPLAY') {
            return;
        }
        clearHover();
        if (newMode !== mode) {
            restoreHidden(hiddenByPicker);
        }
        mode = newMode;
    }

    function findTouchedElement(event) {
        var touch = event.touches && event.touches[0];
        if (!touch) {
            return null;
        }
        return document.elementFromPoint(touch.clientX, touch.clientY);
    }

    document.addEventListener('touchstart', function (event) {
        if (!isPickerMode()) {
            return;
        }
        setHover(findTouchedElement(event));
    }, true);

    document.addEventListener('touchmove', function (event) {
        if (!isPickerMode()) {
            return;
        }
        setHover(findTouchedElement(event));
    }, true);

    document.addEventListener('click', function (event) {
        if (!isPickerMode()) {
            return;
        }
        event.preventDefault();
        event.stopPropagation();
        event.stopImmediatePropagation();
        var el = event.target;
        if (!el || el.nodeType !== 1 || el === document.body || el === document.documentElement) {
            return;
        }
        var selector = selectorFor(el);
        if (!selector) {
            return;
        }
        var kind = mode === 'PICK_KEEP' ? 'KEEP' : 'BLOCK';
        var result = promptNative({type: 'pick', kind: kind, selector: selector});
        if (mode === 'PICK_BLOCK' && result === 'ok') {
            trackHide(el, hiddenByPicker);
        }
    }, true);

    function stopWatching() {
        if (watchTimer !== null) {
            clearInterval(watchTimer);
            watchTimer = null;
        }
    }

    function watchKeep(data) {
        stopWatching();
        var keep = (data && data.keep) ? data.keep : [];
        if (keep.length === 0) {
            return;
        }
        watchTimer = setInterval(function () {
            if (!document.body) {
                return;
            }
            var found = false;
            for (var i = 0; i < keep.length && !found; i++) {
                try {
                    var matches = document.querySelectorAll(keep[i]);
                    for (var j = 0; j < matches.length; j++) {
                        if (matches[j].getClientRects().length > 0) {
                            found = true;
                            break;
                        }
                    }
                } catch (e) {
                    // Ignore invalid selectors.
                }
            }
            if (found) {
                stopWatching();
                promptNative({type: 'found'});
            }
        }, 100);
    }

    ensureStyle();
    window.__catima = {
        version: 1,
        setMode: setMode,
        applyDisplay: applyDisplay,
        watchKeep: watchKeep,
        stopWatching: stopWatching
    };
})();
