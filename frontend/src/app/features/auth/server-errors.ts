import { FieldTree, ValidationError } from '@angular/forms/signals';

export interface ServerErrors {
  /** Errors for fields the form has. Hand these to `submit()`. */
  errors: ValidationError.WithFieldTree[];
  /** Messages for fields the form does not have. Show them on the form, not on an input. */
  unmapped: string[];
}

/**
 * Puts the API's `{field: message}` errors next to the matching inputs.
 * `fields` maps an API field name to its form field, so a rename on either side is one line here.
 */
export function mapServerErrors(
  fields: Record<string, FieldTree<unknown>>,
  fieldErrors: Record<string, string>,
): ServerErrors {
  const result: ServerErrors = { errors: [], unmapped: [] };
  for (const [name, message] of Object.entries(fieldErrors)) {
    const field = Object.hasOwn(fields, name) ? fields[name] : undefined;
    if (field) {
      result.errors.push({ fieldTree: field, kind: 'server', message });
    } else {
      result.unmapped.push(message);
    }
  }
  return result;
}
