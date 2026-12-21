browser.runtime.onMessage.addListener((message) => {
  if (!message || (message.type !== "auth" && message.type !== "overlay" && message.type !== "playback")) return;
  return browser.runtime.sendNativeMessage("browser", message);
});
