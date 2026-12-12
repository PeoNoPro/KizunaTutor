import { test } from 'node:test';
import assert from 'node:assert/strict';
import { canDeleteAssignment } from '../pages/tutor-classrooms/tutor-assignments.js';

test('canDeleteAssignment: chỉ xóa được bài còn sửa được và chưa có ai nộp', () => {
  assert.equal(canDeleteAssignment({ canEdit: true, attemptCount: 0 }), true);
  assert.equal(canDeleteAssignment({ canEdit: true }), true);
  assert.equal(canDeleteAssignment({ canEdit: true, attemptCount: 2 }), false);
  assert.equal(canDeleteAssignment({ canEdit: false, attemptCount: 0 }), false);
  assert.equal(canDeleteAssignment(null), false);
});
