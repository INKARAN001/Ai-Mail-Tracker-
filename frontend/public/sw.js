// Service worker: shows Ai Mail Tracker's push notifications, even when the tab is closed.
// The message is encrypted for this browser; the browser decrypts it before this runs.

self.addEventListener("push", (event) => {
  let data = {};
  try {
    data = event.data ? event.data.json() : {};
  } catch {
    data = {};
  }
  event.waitUntil(
    self.registration.showNotification(data.title || "Ai Mail Tracker", {
      body: data.body || "Something needs your attention.",
      tag: data.tag || "mailtracker-attention",
      icon: "/favicon.png",
      data: { url: "/" },
    }),
  );
});

// A click opens the app, or brings an open tab to the front.
self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((tabs) => {
      const open = tabs.find((t) => new URL(t.url).origin === self.location.origin);
      return open ? open.focus() : self.clients.openWindow(event.notification.data?.url || "/");
    }),
  );
});
