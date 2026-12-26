// The notification API helpers report HTTP and network failures through their callback.
export function waitForNotificationRequest(send) {
  return new Promise((resolve, reject) => {
    send((status) => {
      if (status >= 200 && status < 300) {
        resolve();
      } else {
        reject(new Error(`Notification request failed (status ${status})`));
      }
    });
  });
}
