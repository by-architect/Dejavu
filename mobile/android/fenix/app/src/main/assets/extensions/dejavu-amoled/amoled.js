/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

/* global browser */

"use strict";

const dark = matchMedia("(prefers-color-scheme: dark)");
const skip =
  "head,script,style,noscript,img,picture,video,audio,canvas,svg,iframe,object,embed";
const originals = new WeakMap();
const pending = new Set();
let port;
let observer;
let frame;
let stylesheetTimer;

function rgb(value) {
  const match = /^rgba?\((\d+), (\d+), (\d+)(?:, ([\d.]+))?\)$/.exec(value);
  if (!match || match[4] === "0") {
    return null;
  }
  const [, r, g, b] = match.map(Number);
  const a = Number(match[4] ?? 1);
  return { r, g, b, a, brightness: 0.213 * r + 0.715 * g + 0.072 * b };
}

function colors(element) {
  const style = getComputedStyle(element);
  if (style.backgroundImage !== "none") {
    return null;
  }
  const changes = {};
  if (element === document.documentElement) {
    changes["color-scheme"] = "dark";
  }
  const bg = rgb(style.backgroundColor);
  if (
    element === document.documentElement ||
    (element === document.body && bg)
  ) {
    changes["background-color"] = "black";
  } else if (
    bg &&
    (bg.brightness > 127 ||
      Math.max(bg.r, bg.g, bg.b) - Math.min(bg.r, bg.g, bg.b) < 16)
  ) {
    changes["background-color"] = `rgba(0, 0, 0, ${bg.a})`;
  }
  const fg = rgb(style.color);
  if (fg && fg.brightness < 120) {
    const light = [fg.r, fg.g, fg.b].map(channel =>
      Math.round(180 + 0.29 * channel)
    );
    changes.color = `rgba(${light.join(", ")}, ${fg.a})`;
  }
  return changes;
}

function paint(element, changes) {
  const saved = [];
  const hadStyle = element.hasAttribute("style");
  for (const [name, value] of Object.entries(changes)) {
    const style = element.style;
    const original = style.getPropertyValue(name);
    const priority = style.getPropertyPriority(name);
    style.setProperty(name, value, "important");
    saved.push({
      name,
      original,
      priority,
      applied: style.getPropertyValue(name),
    });
  }
  if (saved.length) {
    originals.set(element, { saved, hadStyle });
  }
}

function restore(element) {
  const entry = originals.get(element);
  if (!entry) {
    return;
  }
  const style = element.style;
  for (const { name, original, priority, applied } of entry.saved) {
    // Keep any inline changes made by the site since the last pass.
    if (
      style.getPropertyValue(name) === applied &&
      style.getPropertyPriority(name) === "important"
    ) {
      style.setProperty(name, original, priority);
    }
  }
  if (!entry.hadStyle && !style.length) {
    element.removeAttribute("style");
  }
  originals.delete(element);
}

function observe() {
  observer.observe(document, {
    subtree: true,
    childList: true,
    attributes: true,
    attributeFilter: ["style", "class"],
  });
}

function flush() {
  frame = null;
  observer.disconnect();
  const elements = new Set();
  for (const root of pending) {
    if (!root.isConnected || root.closest(skip)) {
      continue;
    }
    elements.add(root);
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT, {
      acceptNode: el =>
        el.matches(skip) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT,
    });
    while (walker.nextNode()) {
      elements.add(walker.currentNode);
    }
  }
  pending.clear();
  // Separate style reads from writes to avoid a layout pass for every element.
  elements.forEach(restore);
  const changes = [];
  for (const element of elements) {
    const values = colors(element);
    if (values && Object.keys(values).length) {
      changes.push([element, values]);
    }
  }
  for (const [element, values] of changes) {
    paint(element, values);
  }
  observe();
}

function schedule(root) {
  if (!observer || !root || pending.has(document.documentElement)) {
    return;
  }
  if (root === document.documentElement) {
    pending.clear();
  }
  pending.add(root);
  frame ??= requestAnimationFrame(flush);
}

function stylesheetChanged() {
  clearTimeout(stylesheetTimer);
  stylesheetTimer = setTimeout(() => schedule(document.documentElement), 150);
}

function onLoad(event) {
  if (
    event.target.localName === "link" &&
    event.target.relList.contains("stylesheet")
  ) {
    stylesheetChanged();
  }
}

function update(enabled) {
  if (enabled === Boolean(observer)) {
    return;
  }
  if (!enabled) {
    observer.disconnect();
    observer = null;
    document.removeEventListener("load", onLoad, true);
    cancelAnimationFrame(frame);
    frame = null;
    clearTimeout(stylesheetTimer);
    pending.clear();
    document.querySelectorAll("[style]").forEach(restore);
    return;
  }
  observer = new MutationObserver(records => {
    for (const record of records) {
      if (record.target.localName === "style") {
        stylesheetChanged();
      } else if (record.type === "attributes") {
        schedule(record.target);
      } else {
        for (const node of record.removedNodes) {
          if (node.nodeType === Node.ELEMENT_NODE && !node.isConnected) {
            restore(node);
            node.querySelectorAll("[style]").forEach(restore);
          }
        }
        for (const node of record.addedNodes) {
          if (node.localName === "style") {
            stylesheetChanged();
          } else if (node.nodeType === Node.ELEMENT_NODE) {
            schedule(node);
          }
        }
      }
    }
  });
  document.addEventListener("load", onLoad, true);
  observe();
  schedule(document.documentElement);
}

function disconnect() {
  port?.disconnect();
  port = null;
  update(false);
}

function connect() {
  if (!dark.matches) {
    disconnect();
    return;
  }
  if (port || document.contentType !== "text/html") {
    return;
  }
  const connection = browser.runtime.connectNative("dejavuAmoled");
  port = connection;
  connection.onMessage.addListener(message => {
    if (port === connection) {
      update(message.enabled === true && dark.matches);
    }
  });
  connection.onDisconnect.addListener(() => {
    if (port === connection) {
      port = null;
      update(false);
    }
  });
}

dark.addEventListener("change", connect);
window.addEventListener("pageshow", connect);
window.addEventListener("pagehide", disconnect);
connect();
