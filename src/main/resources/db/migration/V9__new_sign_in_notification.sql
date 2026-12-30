-- New notification type: the user's other devices are told about a sign-in on a new device.
ALTER TABLE IF EXISTS notifications DROP CONSTRAINT IF EXISTS notifications_notification_type_check;
ALTER TABLE IF EXISTS notifications ADD CONSTRAINT notifications_notification_type_check CHECK (notification_type IN (
    'NEW_MESSAGE',
    'APPOINTMENT_REQUESTED', 'APPOINTMENT_RESCHEDULED', 'APPOINTMENT_RESCHEDULED_BY_DOCTOR', 'APPOINTMENT_CONFIRMED',
    'APPOINTMENT_REJECTED', 'APPOINTMENT_CANCELLED', 'APPOINTMENT_REMINDER',
    'ATTACHMENT_SCAN_FAILED', 'MEDICAL_EXPORT_READY', 'MEDICAL_EXPORT_FAILED',
    'NEW_SIGN_IN'
));
