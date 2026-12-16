'use strict';

const { onValueWritten, onValueCreated } = require('firebase-functions/v2/database');
const { initializeApp } = require('firebase-admin/app');
const { getMessaging } = require('firebase-admin/messaging');
const { alertMessage, eventMessage, alertChanged } = require('./payload');

initializeApp();

/** alerts/{incidentId}: new alerts, escalations and closings go to every signed-in phone. */
exports.notifyAlert = onValueWritten('/alerts/{incidentId}', async (change) => {
  const before = change.data.before.val();
  const after = change.data.after.val();
  if (!alertChanged(before, after)) return;
  const message = alertMessage(change.params.incidentId, after);
  if (message) await getMessaging().send(message);
});

/** events/{key}: each new event, once. */
exports.notifyEvent = onValueCreated('/events/{key}', async (event) => {
  const message = eventMessage(event.params.key, event.data.val());
  if (message) await getMessaging().send(message);
});
