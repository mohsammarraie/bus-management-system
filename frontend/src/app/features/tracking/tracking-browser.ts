import { DOCUMENT } from '@angular/common';
import { inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, fromEvent, map, merge } from 'rxjs';

@Injectable({ providedIn: 'root' })
export class TrackingBrowser {
  private readonly document = inject(DOCUMENT);
  readonly window = this.document.defaultView!;
  readonly online = toSignal(
    merge(fromEvent(this.window, 'online'), fromEvent(this.window, 'offline')).pipe(
      map(() => this.window.navigator.onLine),
      distinctUntilChanged(),
    ),
    { initialValue: this.window.navigator.onLine },
  );
  readonly visible = toSignal(
    fromEvent(this.document, 'visibilitychange').pipe(
      map(() => !this.document.hidden),
      distinctUntilChanged(),
    ),
    { initialValue: !this.document.hidden },
  );
}
