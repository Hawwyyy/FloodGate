'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { alertMessage, eventMessage, alertChanged, TOPIC } = require('./payload');

test('alert payload carries raw contract fields as strings', () => {
  const m = alertMessage('inc_1', { deviceId: 'floodgate_01', severity: 'HIGH', state: 'ACTIVE', message: 'Water', timestamp: 5 });
  assert.equal(m.topic, TOPIC);
  assert.deepEqual(m.data, { kind: 'alert', incidentId: 'inc_1', deviceId: 'floodgate_01', severity: 'HIGH', state: 'ACTIVE',
    channel: '', message: 'Water', timestamp: '5' });
  assert.equal(m.android.priority, 'high');
});

test('event payload keys by push key', () => {
  const m = eventMessage('k1', { type: 'MANUAL_CLOSE', deviceId: 'floodgate_01', message: 'closed', timestamp: 7 });
  assert.equal(m.data.key, 'k1');
  assert.equal(m.data.incidentId, '');
});

test('only appearance, escalation and closing are news', () => {
  assert.equal(alertChanged(null, { state: 'ACTIVE' }), true);
  assert.equal(alertChanged({ state: 'ACTIVE', severity: 'LOW' }, { state: 'ACTIVE', severity: 'LOW', message: 'x' }), false);
  assert.equal(alertChanged({ state: 'ACTIVE', severity: 'LOW' }, { state: 'ACTIVE', severity: 'HIGH' }), true);
  assert.equal(alertChanged({ state: 'ACTIVE' }, { state: 'CLOSED' }), true);
  assert.equal(alertChanged({ state: 'ACTIVE' }, null), false);
});
