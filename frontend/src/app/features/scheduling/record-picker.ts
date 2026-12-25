import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  input,
  OnInit,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslocoDirective } from '@jsverse/transloco';
import { catchError, map, of, Subject, switchMap } from 'rxjs';
import { LanguageService } from '../../core/i18n/language.service';
import { Choice, Page, PickerKind } from './scheduling.models';
import { SchedulingApi } from './scheduling.api';

@Component({
  selector: 'app-scheduling-record-picker',
  templateUrl: './record-picker.html',
  styleUrl: './record-picker.scss',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    TranslocoDirective,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecordPicker implements OnInit {
  readonly kind = input.required<PickerKind>();
  readonly activeOnly = input(false);
  readonly selected = input<Choice | null>(null);
  readonly picked = output<Choice>();
  private readonly api = inject(SchedulingApi);
  private readonly destroyRef = inject(DestroyRef);
  private readonly change = viewChild('change', { read: ElementRef<HTMLButtonElement> });
  private readonly requests = new Subject<{ page: number; q: string }>();
  protected readonly language = inject(LanguageService);
  protected readonly query = new FormControl('', { nonNullable: true });
  protected readonly browsing = signal(false);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);
  protected readonly results = signal<Page<Choice> | null>(null);
  private applied = { page: 0, q: '' };

  ngOnInit(): void {
    this.requests
      .pipe(
        switchMap(({ page, q }) => {
          this.loading.set(true);
          this.failed.set(false);
          return this.api.choices(this.kind(), page, q, this.activeOnly()).pipe(
            map((result) => ({ result, failed: false })),
            catchError(() => of({ result: null, failed: true })),
          );
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(({ result, failed }) => {
        this.results.set(result);
        this.failed.set(failed);
        this.loading.set(false);
      });
  }

  protected browse(): void {
    if (this.browsing()) {
      this.browsing.set(false);
      return;
    }
    this.browsing.set(true);
    this.load(0);
  }

  protected submitSearch(event: Event): void {
    event.preventDefault();
    event.stopPropagation();
    this.load(0, this.query.value.trim().slice(0, 100));
  }

  protected load(page: number, q = this.applied.q): void {
    this.applied = { page, q };
    this.requests.next(this.applied);
  }

  protected retry(): void {
    this.load(this.applied.page);
  }

  protected select(choice: Choice): void {
    this.picked.emit(choice);
    this.browsing.set(false);
    this.change()?.nativeElement.focus();
  }
}
