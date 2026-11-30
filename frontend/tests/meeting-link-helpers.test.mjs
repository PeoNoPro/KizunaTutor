import { test } from 'node:test';
import assert from 'node:assert/strict';
import { meetingLinkError, linkToPrefill, MSG_MEETING_LINK_FORMAT, MSG_MEETING_LINK_LENGTH } from '../js/meeting-link-helpers.js';

const LINK = 'https://meet.google.com/abc-defg-hij';

test('kiểm tra link: để trống hợp lệ; phải bắt đầu http(s)://, không khoảng trắng, tối đa 500 ký tự', () => {
  assert.equal(meetingLinkError(''), '');
  assert.equal(meetingLinkError('   '), '');
  assert.equal(meetingLinkError(LINK), '');
  assert.equal(meetingLinkError('http://zoom.us/j/123'), '');
  assert.equal(meetingLinkError('meet.google.com/abc'), MSG_MEETING_LINK_FORMAT);
  assert.equal(meetingLinkError('https://meet.google.com/a b'), MSG_MEETING_LINK_FORMAT);
  assert.equal(meetingLinkError(`https://x.vn/${'a'.repeat(490)}`), MSG_MEETING_LINK_LENGTH);
});

test('tự điền chỉ khi ô trống và có link mặc định hợp lệ; không ghi đè link riêng', () => {
  assert.equal(linkToPrefill('', LINK), LINK);
  assert.equal(linkToPrefill('  ', ` ${LINK} `), LINK);
  assert.equal(linkToPrefill('https://meet.google.com/rieng-cua-lop', LINK), null);
  assert.equal(linkToPrefill('', ''), null);
  assert.equal(linkToPrefill('', null), null);
  assert.equal(linkToPrefill('', 'khong-phai-link'), null);
});
