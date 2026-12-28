# Map hosting

## Idea
The map areas of `map-cells.md` are built on request and served to every phone and the browser planner. Two parts do
this: an always-on **doorman** that answers the app (requests, progress, files) and keeps the queue, and a **builder**
that runs only while there is something to build and stops when it is done. Nothing costs money while nobody asks for
a new area; finished areas are served from storage that charges nothing for downloads.

A published area version is never changed. A new build goes into a new version folder, and the pointer to the current
version moves only after every file of it is uploaded. So a phone in the middle of a download always finishes a
complete, consistent version, and a broken build never breaks what is already served.

Someone waiting for their own area goes first; background work (route margins, refreshes, rebuilds for a newer map
style) fills the rest and never takes the last free builder. Hard limits on builds per hour and per day, not a budget
mail, are what keep a loop from running up costs.

Test and production are separate environments with their own server, storage, builder and app key; production changes
only with the owner's approval. How to set up, deploy and operate them lives with the scripts and workflows in
`tools/cloud/`, `tools/dev/` and `.github/workflows/`.

## Requirements
**What the app gets**
1. The app asks for areas with a reason (own point, close neighbours, route margin, ahead on a tour, refresh) and
   gets, per area, its state: ready (with version and size), queued (with position), building (with step and
   progress), or failed (with a plain reason).
2. Every queued or building area has an honest, smoothly moving estimate of when it is ready, learned from real builds
   on the current machine size and including the time to fetch new source data. When a limit, not a busy builder,
   holds an area, the answer says which limit and when it ends, and gives no time estimate it cannot keep.
3. The server tells the app how often to ask again; the app asks only while it is in the foreground and something is
   pending.
4. A ready area has a manifest listing every file with size and checksum; files download with resume and are cached as
   immutable.
5. Requests are idempotent: asking again joins the same job, never starts a second build of the same area.
6. Open sea and other places without map data fail at once and for good, with a plain reason.

**Building**
7. Any area on earth can be built: the builder picks the source data that covers the area and its margin by itself,
   keeps it, and refreshes it when it is older than about a month.
8. Someone waiting goes first, then their close neighbours, then background work; one builder is always kept free for
   someone waiting.
9. Several areas build at the same time; two builds never download the same source data twice.
10. An area whose data is older than about a month is still served at once, and a refresh is queued.
11. A newer map style that needs data older areas lack queues their rebuild; while it builds, an area that the
    released apps can still use stays ready. Only the parts that changed are rebuilt when the data date is the same.
   A person can also have only the places rebuilt, whatever the data date (new kinds of places): every other part of the
   area stays, so a phone loads one small file per area. An area is never built whole on this way.
12. After a style change the areas asked for in the last month are rebuilt ahead of time, so phones find them ready.
13. A failed build is retried a few times, then reported as failed; it is tried again after the next server update.
14. A region package (the region view below the detailed zooms) is built and served like an area; the server never
    builds one by itself – the app asks for it.

**Safety and cost**
15. Only the app with a valid key may use the API; requests per client are rate-limited. No plain IP address is stored
    or logged.
16. Hard caps on builds at once, per hour and per day, on queue length and on areas per request; builds can be switched
    off at once, while finished maps keep loading.
17. Each environment's builder can only write its own storage; the doorman can only start and stop its own builder.
18. The current version and the one before it are kept; older versions go after a grace period, so a download that
    started on an old manifest can finish.
