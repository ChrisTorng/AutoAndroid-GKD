# Local notification-opening rules

In the Private Snapshots dashboard, open **Notification rules**, grant notification access and enable the AutoAndroid accessibility service. Import a JSON rule from a file or the clipboard. New and changed rules start disabled; enable the individual rule to use it.

Example (replace the values with the actual notification text):

```json
{"version":1,"id":"example","name":"Open notification","appId":"com.example.app","title":"New message","text":"Example text","action":"openNotification"}
```

The package, title and body must match exactly. The listener uses only the posting application's activity content intent, never action buttons. It skips group summaries and deduplicates each active notification. Rule contents stay on the device. A locked/asleep device or Android's background-activity policy may prevent opening. Requires Android 12+; test on the device. The status "open requested" confirms only dispatch, not the resulting screen.

The operation recorder excludes Microsoft Authenticator screens from recording.
