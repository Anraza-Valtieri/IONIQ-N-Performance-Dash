// Exercise the actual dashboard script against the element IDs in its HTML.
// Pass the assets directory to check a translated build or an extracted APK.
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const assets = process.argv[2] || path.join(__dirname, "..", "app", "assets");
const read = name => fs.readFileSync(path.join(assets, name), "utf8");
const nodes = new Map();

function element() {
  return {
    attributes: {},
    events: {},
    setAttribute(name, value) { this.attributes[name] = value; },
    addEventListener(name, handler) { this.events[name] = handler; },
    appendChild(child) { nodes.set(child.attributes.id, child); }
  };
}

for (const match of read("dashboard.html").matchAll(/\bid="([^"]+)"/g)) {
  nodes.set(match[1], element());
}
const document = {getElementById: id => nodes.get(id), createElementNS: element};
const window = {location: {href: ""}, setInterval() {}};
vm.runInNewContext(read("live.js"), {document, window}, {filename: "live.js"});

function click(id) {
  window.location.href = "";
  nodes.get(id).events.click();
  return window.location.href;
}

const power = "soundPowerButton";
const studio = "soundSettingsButton";
const state = window.NSound.state;

// A query, a disconnect or a command in flight must never toggle playback.
assert.equal(click(power), "");
for (const status of ["unavailable", "off", "pending", "on", "preparing", "unavailable"]) {
  const ready = ["off", "on", "preparing"].includes(status);
  state(status, ready, "");
  assert.equal(nodes.get(power).attributes["aria-disabled"], String(!ready));
  assert.equal(nodes.get(power).attributes["aria-checked"], String(status === "on"));
  assert.equal(click(power), ready ? "nperf://sound-power" : "");
  if (status === "off" || status === "on") {
    assert.equal(nodes.get("soundPowerLabel").textContent, status.toUpperCase());
  }
  assert.equal(click(studio), "nperf://sound-settings");
  assert.equal(click("menuButton"), "nperf://settings");
}
console.log("Dashboard power switch and both settings buttons passed.");
