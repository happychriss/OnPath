// My position for the locate control and "Go here" (the app's LocateControl + GPS dot). The browser asks for
// permission on the first use; nothing is sent anywhere.
import * as maplibregl from 'maplibre-gl';
import { t } from './i18n';
import { flightMs } from './slices';

/** The app's GpsStatus names (recording/LocationTracker.kt), plus UNKNOWN = not asked yet. */
export type GpsState = 'UNKNOWN' | 'NO_PERMISSION' | 'OFF' | 'SEARCHING' | 'WEAK' | 'GOOD';

export class Position {
  status: GpsState = 'geolocation' in navigator ? 'UNKNOWN' : 'OFF';
  fix: [number, number] | null = null;
  following = false;
  private watch: number | null = null;
  private dot: maplibregl.Marker | null = null;
  private waiters: ((p: [number, number] | null) => void)[] = [];

  constructor(private map: maplibregl.Map, private onChange: () => void) {
    // Following ends on ANY camera move that is not its own (the app's rule: before an intended camera fly – a search
    // result, fitting a route, a point list tap – following stops; owner 2026-10-30: after picking a search result the
    // next GPS fix pulled the map back to the position). Moves marked { keepFollow: true } (compass north) keep it.
    map.on('movestart', (e) => {
      if (this.following && !(e as unknown as { keepFollow?: boolean }).keepFollow) { this.following = false; onChange(); }
    });
  }

  /** CSS class of the small dot on the locate button (good / weak / searching / bad, like the app's gpsColor). */
  get dotClass(): string {
    return this.status === 'GOOD' ? 'good' : this.status === 'WEAK' ? 'weak'
      : this.status === 'SEARCHING' || this.status === 'UNKNOWN' ? 'grey' : 'bad';
  }

  /** Locate button: centre on my position and follow it until the map is moved by hand. */
  locate() {
    this.following = true;
    this.start();
    if (this.fix) this.toMe();
    this.onChange();
  }

  /** The map flies to my position (which flight, 0 = none); a fix on the way does not start it again, it is followed after it ([late]). */
  private flight = 0;
  private flights = 0;
  private late = false;

  /** The map to my position: the arc of a found place's flight, its time by the way (the app's MapFlight). */
  private toMe() {
    const center: [number, number] = [this.fix![1], this.fix![0]], zoom = Math.max(this.map.getZoom(), 15);
    const my = this.flight = ++this.flights;
    this.late = false;
    this.map.flyTo({ center, zoom, duration: flightMs(this.map, center, zoom, 500) }, { keepFollow: true });
    if (!this.map.isMoving()) { this.flight = 0; return; } // reduced motion: there at once
    this.map.once('moveend', () => { // asked for after flyTo: it ends an older move first
      if (this.flight !== my) return; // another flight took over
      this.flight = 0;
      const c = this.map.getCenter();
      if (Math.abs(c.lng - center[0]) + Math.abs(c.lat - center[1]) > 1e-4) { // a finger ended it on the way: following too
        if (this.following) { this.following = false; this.onChange(); }
      } else if (this.late && this.following) this.toMe();
    });
  }

  /** The position once (for "Go here"): the last fix, or the next one within 20 s; null when there is none. */
  once(): Promise<[number, number] | null> {
    if (this.fix) return Promise.resolve(this.fix);
    this.start();
    if (this.status === 'OFF' || this.status === 'NO_PERMISSION') return Promise.resolve(null);
    return new Promise((resolve) => {
      this.waiters.push(resolve);
      setTimeout(() => { const i = this.waiters.indexOf(resolve); if (i >= 0) { this.waiters.splice(i, 1); resolve(null); } }, 20_000);
    });
  }

  /**
   * The click at [pt] (map pixels) is on my position dot (the app's MapGestures.onPosition, owner 2026-12-13): within
   * 24 px for a finger ([coarse], the app's POSITION_RADIUS_DP), 12 px for a mouse (the dot is 22 px wide); false while no
   * dot is shown.
   */
  onDot(pt: { x: number; y: number }, coarse: boolean): boolean {
    if (!this.fix || !this.dot) return false;
    const s = this.map.project([this.fix[1], this.fix[0]]);
    const r = coarse ? 24 : 12;
    return (s.x - pt.x) ** 2 + (s.y - pt.y) ** 2 <= r * r;
  }

  private start() {
    if (this.watch != null || !('geolocation' in navigator)) return;
    this.status = 'SEARCHING';
    this.watch = navigator.geolocation.watchPosition((p) => {
      this.fix = [p.coords.latitude, p.coords.longitude];
      this.status = p.coords.accuracy <= 50 ? 'GOOD' : 'WEAK';
      this.draw();
      if (this.following) { if (this.flight) this.late = true; else this.toMe(); }
      this.waiters.splice(0).forEach((w) => w(this.fix));
      this.onChange();
    }, (err) => {
      if (err.code === err.PERMISSION_DENIED) {
        this.status = 'NO_PERMISSION';
        // the next click on Locate asks again (after the user allowed it in the browser)
        if (this.watch != null) navigator.geolocation.clearWatch(this.watch);
        this.watch = null;
      }
      else if (err.code === err.POSITION_UNAVAILABLE) this.status = 'OFF';
      if (this.status === 'NO_PERMISSION' || this.status === 'OFF') {
        this.following = false;
        this.waiters.splice(0).forEach((w) => w(null));
      }
      this.onChange();
    }, { enableHighAccuracy: true, maximumAge: 10_000 });
  }

  private draw() {
    if (!this.fix) return;
    if (!this.dot) {
      const el = document.createElement('div');
      el.className = 'mypos';
      el.title = t('maps_row_your_position');
      this.dot = new maplibregl.Marker({ element: el }).setLngLat([this.fix[1], this.fix[0]]).addTo(this.map);
    } else this.dot.setLngLat([this.fix[1], this.fix[0]]);
  }
}

