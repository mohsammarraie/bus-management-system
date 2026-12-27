import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { TranslocoDirective } from '@jsverse/transloco';
import { map, timer } from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { SERVICE_ZONE } from '../scheduling/scheduling.models';
import { DriverSharing } from './driver-sharing.service';
import { TrackingMap } from './tracking-map';
import { TRACKING_TRANSLATIONS } from './tracking-translations';

@Component({
  selector: 'app-driver-location',
  templateUrl: './driver-location.html',
  styleUrl: './driver-location.scss',
  imports: [MatButtonModule, TranslocoDirective, TrackingMap],
  providers: [TRACKING_TRANSLATIONS],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DriverLocation {
  readonly tripId = input.required<number>();
  protected readonly sharing = inject(DriverSharing);
  private readonly language = inject(LanguageService);
  private readonly now = toSignal(timer(0, 1000).pipe(map(() => Date.now())), {
    initialValue: Date.now(),
  });
  protected readonly watching = computed(() => this.sharing.tripId() === this.tripId());
  protected readonly position = computed(() => (this.watching() ? this.sharing.position() : null));
  protected readonly stale = computed(() => {
    const position = this.position();
    return !!position && this.now() - Date.parse(position.capturedAt) >= 30000;
  });
  protected readonly status = computed(() => {
    const state = this.sharing.state();
    if (this.sharing.tripId() !== null && !this.watching()) return 'idle';
    return state === 'sharing' && this.stale() ? 'stale' : state;
  });

  protected captureTime(value: string): string {
    return new Intl.DateTimeFormat(this.language.locale(), {
      timeStyle: 'medium',
      timeZone: SERVICE_ZONE,
    }).format(new Date(value));
  }
}
