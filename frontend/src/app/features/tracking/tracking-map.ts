import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  effect,
  ElementRef,
  input,
  OnDestroy,
  signal,
  viewChild,
  ViewEncapsulation,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { TranslocoDirective } from '@jsverse/transloco';
import {
  circleMarker,
  map,
  tileLayer,
  type CircleMarker,
  type Map as LeafletMap,
} from 'leaflet/dist/leaflet-src.esm.js';
import type { Position } from './tracking.api';

const TILE_URL = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';

@Component({
  selector: 'app-tracking-map',
  templateUrl: './tracking-map.html',
  styleUrl: './tracking-map.scss',
  imports: [MatButtonModule, TranslocoDirective],
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TrackingMap implements OnDestroy {
  readonly position = input.required<Position>();
  readonly stale = input(false);
  protected readonly tilesFailed = signal(false);
  private readonly canvas = viewChild.required<ElementRef<HTMLElement>>('canvas');
  private readonly instance = signal<LeafletMap | null>(null);
  private marker?: CircleMarker;
  private resize?: ResizeObserver;

  constructor() {
    afterNextRender(() => {
      const { latitude, longitude } = this.position();
      const element = this.canvas().nativeElement;
      const instance = map(element, {
        zoomControl: false,
        attributionControl: false,
        scrollWheelZoom: false,
        minZoom: 2,
        maxZoom: 19,
      }).setView([latitude, longitude], 15);
      tileLayer(TILE_URL, { referrerPolicy: 'strict-origin-when-cross-origin' })
        .on('tileerror', () => this.tilesFailed.set(true))
        .on('loading', () => this.tilesFailed.set(false))
        .addTo(instance);
      this.resize = new ResizeObserver(() => instance.invalidateSize({ pan: false }));
      this.resize.observe(element);
      this.instance.set(instance);
    });

    effect(() => {
      const instance = this.instance();
      if (!instance) return;
      const { latitude, longitude } = this.position();
      const color = this.stale() ? '#554b38' : '#064a87';
      if (!this.marker) {
        this.marker = circleMarker([latitude, longitude], {
          radius: 10,
          weight: 3,
          color: '#ffffff',
          fillColor: color,
          fillOpacity: 1,
          interactive: false,
        }).addTo(instance);
      } else {
        this.marker.setLatLng([latitude, longitude]).setStyle({ fillColor: color });
      }
    });
  }

  protected recenter(): void {
    const { latitude, longitude } = this.position();
    this.instance()?.panTo([latitude, longitude]);
  }

  protected zoom(step: number): void {
    this.instance()?.zoomIn(step);
  }

  ngOnDestroy(): void {
    this.resize?.disconnect();
    this.instance()?.remove();
  }
}
