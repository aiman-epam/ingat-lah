import { signal } from '@angular/core';
import { FieldTree, form } from '@angular/forms/signals';
import { TestBed } from '@angular/core/testing';
import { mapServerErrors } from './server-errors';

describe('mapServerErrors', () => {
  function aForm() {
    return TestBed.runInInjectionContext(() => form(signal({ email: '', password: '' })));
  }

  it('puts each message on the field with the same name', () => {
    const f = aForm();
    const fields: Record<string, FieldTree<unknown>> = { email: f.email, password: f.password };

    const result = mapServerErrors(fields, { email: 'must be valid', password: 'too short' });

    expect(result.unmapped).toEqual([]);
    expect(result.errors).toEqual([
      { fieldTree: f.email, kind: 'server', message: 'must be valid' },
      { fieldTree: f.password, kind: 'server', message: 'too short' },
    ]);
  });

  it('keeps a message for an unknown field apart, so it is not lost', () => {
    const f = aForm();

    const result = mapServerErrors({ email: f.email }, { nickname: 'not allowed' });

    expect(result.errors).toEqual([]);
    expect(result.unmapped).toEqual(['not allowed']);
  });

  it('does not treat inherited names such as toString as fields', () => {
    const result = mapServerErrors({}, { toString: 'odd' });

    expect(result.unmapped).toEqual(['odd']);
  });

  it('returns nothing for no errors', () => {
    expect(mapServerErrors({}, {})).toEqual({ errors: [], unmapped: [] });
  });
});
