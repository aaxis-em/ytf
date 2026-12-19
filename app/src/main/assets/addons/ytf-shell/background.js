browser.runtime.onMessage.addListener((message) => {
  if (!message || (message.type !== "auth" && message.type !== "overlay")) return;
  return browser.runtime.sendNativeMessage("browser", message);
});
