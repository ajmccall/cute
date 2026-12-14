import assert from 'node:assert/strict';
import { test } from 'node:test';

test('temporary PR checks validation reports a failing service test', () => {
  assert.fail('Intentional failure for the #119 PR-check validation');
});
