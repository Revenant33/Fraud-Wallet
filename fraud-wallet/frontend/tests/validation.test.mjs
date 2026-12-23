import test from 'node:test'
import assert from 'node:assert/strict'
import { isAccountId, isMoney, statusTone } from '../src/validation.ts'

test('account IDs must be UUIDs', () => {
  assert.equal(isAccountId(' a1000000-0000-4000-8000-000000000001 '), true)
  assert.equal(isAccountId('FW123456789012'), false)
  assert.equal(isAccountId(''), false)
})

test('money validation matches the API limits', () => {
  for (const value of ['0.01', '12', '12.50', '1000000']) assert.equal(isMoney(value, 0.01), true)
  for (const value of ['0', '-1', '1.001', '1000000.01', 'NaN', '1e3', '']) assert.equal(isMoney(value, 0.01), false)
  assert.equal(isMoney('0', 0), true)
})

test('unknown and in-flight statuses remain pending', () => {
  assert.equal(statusTone('COMPLETED'), 'success')
  assert.equal(statusTone('FAILED'), 'danger')
  assert.equal(statusTone('PENDING'), 'pending')
  assert.equal(statusTone('UNDER_REVIEW'), 'pending')
})
