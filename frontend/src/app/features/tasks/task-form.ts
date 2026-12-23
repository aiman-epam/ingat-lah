import { maxLength, required, schema, validate } from '@angular/forms/signals';
import {
  CreateTaskRequest,
  Task,
  TaskPriority,
  TaskStatus,
  UpdateTaskRequest,
} from '../../core/api/api-types';

// The same limits as CreateTaskRequest and UpdateTaskRequest in the backend.
const TITLE_MAX = 200;
const DESCRIPTION_MAX = 2000;
const TITLE_REQUIRED = 'Give the task a title.';

/** An empty field is `''`, never `null`. */
export interface TaskFormModel {
  title: string;
  description: string;
  priority: TaskPriority;
  dueDate: string;
  /** Only on the edit form: a new task is always TODO. */
  status: TaskStatus;
  /** Only for a team task: a member's id, or `''` for nobody (the API cannot unassign). */
  assigneeId: string;
}

export function toModel(task?: Task): TaskFormModel {
  return {
    title: task?.title ?? '',
    description: task?.description ?? '',
    priority: task?.priority ?? 'MEDIUM',
    dueDate: task?.dueDate ?? '',
    status: task?.status ?? 'TODO',
    assigneeId: task?.assignee?.id ?? '',
  };
}

export function toRequest(model: TaskFormModel): CreateTaskRequest {
  return {
    title: model.title,
    priority: model.priority,
    ...(model.description !== '' && { description: model.description }),
    ...(model.dueDate !== '' && { dueDate: model.dueDate }),
  };
}

export function toUpdateRequest(model: TaskFormModel, version: number): UpdateTaskRequest {
  return { ...toRequest(model), status: model.status, version };
}

export const taskSchema = schema<TaskFormModel>((path) => {
  required(path.title, { message: TITLE_REQUIRED });
  // The backend's @NotBlank also rejects only spaces.
  validate(path.title, ({ value }) =>
    value() !== '' && value().trim() === ''
      ? { kind: 'blank', message: TITLE_REQUIRED }
      : undefined,
  );
  maxLength(path.title, TITLE_MAX, { message: `Use at most ${TITLE_MAX} characters.` });
  maxLength(path.description, DESCRIPTION_MAX, {
    message: `Use at most ${DESCRIPTION_MAX} characters.`,
  });
});
