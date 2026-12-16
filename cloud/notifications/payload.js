'use strict';

/**
 * Builds the FCM data message for one alert or event. The app maps it with the same rules as its
 * synced copy (ActivityEvents.fromPush), so the payload carries raw contract fields, not wording.
 * All data values must be strings.
 */
const TOPIC = 'floodgate-activity';

function str(v) {
  return v === undefined || v === null ? '' : String(v);
}

function alertMessage(incidentId, alert) {
  if (!alert || typeof alert !== 'object') return null;
  return {
    topic: TOPIC,
    data: {
      kind: 'alert',
      incidentId: str(alert.incidentId || incidentId),
      deviceId: str(alert.deviceId),
      severity: str(alert.severity),
      state: str(alert.state || 'ACTIVE'),
      channel: str(alert.channel),
      message: str(alert.message),
      timestamp: str(alert.timestamp || Date.now()),
    },
    // Data-only and high priority: the app builds the notification itself (channels, grouping, dedupe),
    // and Android wakes it even when it isn't running.
    android: { priority: 'high', ttl: 3600 * 1000 },
  };
}

function eventMessage(key, event) {
  if (!event || typeof event !== 'object') return null;
  return {
    topic: TOPIC,
    data: {
      kind: 'event',
      key: str(key),
      type: str(event.type || 'UNKNOWN'),
      deviceId: str(event.deviceId),
      incidentId: str(event.incidentId),
      message: str(event.message),
      timestamp: str(event.timestamp || Date.now()),
    },
    android: { priority: 'high', ttl: 3600 * 1000 },
  };
}

/** An alert is news when it appears, changes severity, or closes. Other rewrites are not. */
function alertChanged(before, after) {
  if (!after) return false;
  if (!before) return true;
  return before.state !== after.state || before.severity !== after.severity;
}

module.exports = { TOPIC, alertMessage, eventMessage, alertChanged };
