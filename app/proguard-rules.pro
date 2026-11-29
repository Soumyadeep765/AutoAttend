# Release minify is off. These rules keep the manifest components if minify is enabled later.
-keep class app.autoattend.telecom.AutoAttendInCallService { *; }
-keep class app.autoattend.telecom.InCallActionReceiver { *; }
-keep class app.autoattend.alarm.CallAlarmReceiver { *; }
-keep class app.autoattend.alarm.ScheduleRecoveryReceiver { *; }
-keep class app.autoattend.alarm.AttendanceCallService { *; }
