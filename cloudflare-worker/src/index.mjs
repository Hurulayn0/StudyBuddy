import { instantDelivery } from "./instant.mjs";
import { directoryAccounts, syncDirectory } from "./directory.mjs";
import { drainQueue, fcmSender } from "./delivery.mjs";
import { Firestore } from "./firestore.mjs";
import { GoogleRequests, serviceToken } from "./google.mjs";

export default {
  fetch(request, env) { return instantDelivery(request, env); },
  async scheduled(controller, env) {
    const requests = new GoogleRequests();
    const project = env.FIREBASE_PROJECT_ID;
    try {
      if (project !== "studybuddy-78253") throw new Error("Unexpected Firebase project");
      const token = await serviceToken(requests, env);
      const db = new Firestore(requests, project, token);
      const accounts = directoryAccounts(requests, project, token);
      if (controller.cron === "*/30 * * * *") {
        console.log("Student directory reconciled", { count: await syncDirectory(db, accounts) });
      } else if (controller.cron === "* * * * *") {
        const results = await drainQueue(db, { accounts, send: fcmSender(requests, project, token) });
        if (results.failed || results.completed || results.rejected) {
          console.log("Announcement queue", { ...results, subrequests: requests.used });
        }
        if (results.failed) throw new Error("Announcement processing failed");
      }
    } catch (error) {
      const reason = [error.service ?? "Worker", error.code ?? "UNEXPECTED"];
      console.error("StudyBuddy scheduled invocation failed", ...reason);
      throw new Error(reason.join(" "));
    }
  },
};
