import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { FormField, form, maxLength, submit } from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { ApiClient } from '../../core/api/api-client';
import { ApiError, Team, UpdateTeamRequest } from '../../core/api/api-types';
import { Connection } from '../../core/api/connection';
import { FieldErrors } from '../../shared/field-errors';
import { Modal } from '../../shared/modal';
import { mapServerErrors } from '../../shared/server-errors';

const DESCRIPTION_MAX = 500;

/** The leader's dialog for the team description. Saving an empty one clears it. */
@Component({
  selector: 'app-edit-team-description',
  imports: [FieldErrors, FormField, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-modal labelledBy="description-title" (dismiss)="closed.emit()">
      <h2 id="description-title" class="text-lg font-semibold">Team description</h2>
      <form novalidate (submit)="save($event)">
        <label class="mt-3 block text-sm font-medium text-slate-700" for="team-description"
          >What is {{ team().name }} about?</label
        >
        <textarea
          id="team-description"
          rows="5"
          class="field"
          [formField]="form.description"
        ></textarea>
        <app-field-errors [field]="form.description" />
        @if (error()) {
          <p class="mt-3 text-sm text-red-700" role="alert" data-testid="error">{{ error() }}</p>
        }
        <div class="mt-5 flex justify-end gap-2">
          <button type="button" class="btn-secondary" data-testid="cancel" (click)="closed.emit()">
            Cancel
          </button>
          <button
            type="submit"
            class="btn-primary"
            data-testid="save"
            [attr.aria-disabled]="saving()"
          >
            Save
          </button>
        </div>
      </form>
    </app-modal>
  `,
})
export class EditTeamDescription {
  readonly team = input.required<Team>();
  readonly closed = output<void>();
  readonly saved = output<void>();

  private readonly api = inject(ApiClient);
  private readonly connection = inject(Connection);
  private destroyed = false;

  /** Starts with the current description. */
  protected readonly model = linkedSignal({
    source: this.team,
    computation: (team) => ({ description: team.description ?? '' }),
  });
  protected readonly form = form(this.model, (path) => {
    maxLength(path.description, DESCRIPTION_MAX, {
      message: `Keep the description to ${DESCRIPTION_MAX} characters.`,
    });
  });
  protected readonly saving = signal(false);
  protected readonly error = signal('');

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.destroyed = true));
  }

  protected async save(event: Event): Promise<void> {
    event.preventDefault();
    if (this.saving()) {
      return;
    }
    this.error.set('');
    this.saving.set(true);
    try {
      await submit(this.form, async () => {
        const request: UpdateTeamRequest = { description: this.model().description.trim() };
        try {
          await firstValueFrom(
            this.api.patch<Team>(`/api/teams/${encodeURIComponent(this.team().id)}`, request),
          );
        } catch (caught) {
          return this.fail(caught as ApiError);
        }
        this.saved.emit();
        if (!this.destroyed) {
          this.closed.emit();
        }
        return undefined;
      });
    } finally {
      this.saving.set(false);
    }
  }

  private fail(error: ApiError) {
    const { errors, unmapped } = mapServerErrors(
      { description: this.form.description },
      error.fieldErrors,
    );
    if (unmapped.length > 0) {
      this.error.set(unmapped.join(' '));
    } else if (errors.length === 0) {
      // The dialog covers the shell banner, so the message is shown here, and only here.
      this.connection.clear();
      this.error.set(error.message);
    }
    return errors;
  }
}
