import { HttpErrorResponse } from '@angular/common/http';
import { computed, effect, inject, Injectable, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, EMPTY, exhaustMap, fromEvent, Subject, switchMap } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { LocationSample, Position, TrackingApi, trackingErrorCode } from './tracking.api';
import { TrackingBrowser } from './tracking-browser';

export type SharingState =
  | 'idle'
  | 'waiting'
  | 'sharing'
  | 'offline'
  | 'paused'
  | 'denied'
  | 'unavailable'
  | 'poorAccuracy'
  | 'gpsUnavailable'
  | 'uploadFailed'
  | 'tripEnded';

@Injectable({ providedIn: 'root' })
export class DriverSharing {
  private readonly auth = inject(AuthService);
  private readonly browser = inject(TrackingBrowser);
  private readonly api = inject(TrackingApi);
  private readonly allowed = computed(
    () => this.auth.hasAnyRole('DRIVER') && !this.auth.loggingOut(),
  );
  private readonly watchTrip = signal<number | null>(null);
  private readonly status = signal<SharingState>('idle');
  private readonly latest = signal<Position | null>(null);
  private readonly sessions = new Subject<number | null>();
  private readonly samples = new Subject<LocationSample>();
  private lastAttempt = -Infinity;
  private latestCaptured = -Infinity;

  readonly tripId = this.watchTrip.asReadonly();
  readonly state = this.status.asReadonly();
  readonly position = this.latest.asReadonly();

  constructor() {
    this.sessions
      .pipe(
        switchMap((id) =>
          id === null
            ? EMPTY
            : this.samples.pipe(
                exhaustMap((sample) =>
                  this.api.publish(id, sample).pipe(
                    catchError((error: unknown) => {
                      const code = trackingErrorCode(error);
                      if (code === 'LOCATION_TRIP_ENDED') this.stop('tripEnded');
                      else if (
                        error instanceof HttpErrorResponse &&
                        [401, 403, 404].includes(error.status)
                      )
                        this.stop('uploadFailed');
                      else if (error instanceof HttpErrorResponse && error.status === 429) {
                        this.lastAttempt = this.browser.window.performance.now();
                        this.status.set('waiting');
                      } else this.status.set('uploadFailed');
                      return EMPTY;
                    }),
                  ),
                ),
              ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((position) => {
        this.latest.set(position);
        this.status.set('sharing');
      });

    effect((onCleanup) => {
      if (this.watchTrip() === null) return;
      if (!this.allowed()) {
        this.stop();
        return;
      }
      if (!this.browser.visible() || !this.browser.online()) {
        this.status.set(this.browser.online() ? 'paused' : 'offline');
        return;
      }
      this.status.set('waiting');
      const location = this.browser.window.navigator.geolocation;
      let watching = true;
      this.sessions.next(this.watchTrip());
      const watch = location.watchPosition(
        (fix) => {
          if (watching) this.handleFix(fix);
        },
        (error) => {
          if (!watching) return;
          if (error.code === 1) this.stop('denied');
          else this.status.set('gpsUnavailable');
        },
        { enableHighAccuracy: true, maximumAge: 0, timeout: 15000 },
      );
      onCleanup(() => {
        watching = false;
        location.clearWatch(watch);
        this.sessions.next(null);
      });
    });

    fromEvent(this.browser.window, 'pagehide')
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.stop());
  }

  start(tripId: number): void {
    if (this.watchTrip() === tripId || !this.allowed()) return;
    this.stop();
    const window = this.browser.window;
    if (!window.isSecureContext || !window.navigator.geolocation) {
      this.status.set('unavailable');
      return;
    }
    this.lastAttempt = -Infinity;
    this.latestCaptured = -Infinity;
    this.watchTrip.set(tripId);
  }

  stop(state: SharingState = 'idle'): void {
    this.sessions.next(null);
    this.watchTrip.set(null);
    this.latest.set(null);
    this.status.set(state);
  }

  tripEnded(tripId: number): void {
    if (this.watchTrip() === tripId) this.stop('tripEnded');
  }

  private handleFix(fix: GeolocationPosition): void {
    if (
      this.watchTrip() === null ||
      !this.browser.online() ||
      !this.browser.visible() ||
      !this.allowed()
    )
      return;

    const { latitude, longitude, accuracy } = fix.coords;
    if (!Number.isFinite(accuracy) || accuracy < 0 || accuracy > 100) {
      this.status.set('poorAccuracy');
      return;
    }
    const now = this.browser.window.performance.now();
    if (
      now - this.lastAttempt < 5200 ||
      fix.timestamp <= this.latestCaptured ||
      Date.now() - fix.timestamp >= 30000
    )
      return;
    this.lastAttempt = now;
    this.latestCaptured = fix.timestamp;
    this.samples.next({
      latitude,
      longitude,
      accuracyMeters: accuracy,
      capturedAt: new Date(fix.timestamp).toISOString(),
    });
  }
}
