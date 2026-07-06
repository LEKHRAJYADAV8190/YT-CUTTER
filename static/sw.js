self.addEventListener("install", (e) => {
  e.waitUntil(caches.open("ytcutter-v1").then((c) => c.addAll(["/", "/style.css", "/app.js"])));
});

self.addEventListener("fetch", (e) => {
  if (e.request.method !== "GET") return;
  e.respondWith(
    caches.match(e.request).then((cached) => cached || fetch(e.request))
  );
});
