const { isDeepStrictEqual } = require("node:util");

async function syncStudentDirectory(db, auth) {
  const directory = db.doc("directories/students");
  const profiles = await db.collection("users").where("role", "==", "student").select("name", "displayName").get();
  const eligible = new Map(profiles.docs.map(doc => [doc.id, doc.get("displayName") || doc.get("name")]));
  const entries = [];
  let pageToken;
  do {
    const page = await auth.listUsers(1000, pageToken);
    for (const user of page.users) {
      if (!eligible.has(user.uid) || user.disabled) continue;
      const email = user.email || "";
      const profileName = eligible.get(user.uid);
      const name = user.displayName?.trim() || (typeof profileName === "string" && profileName.trim()) || "Student";
      entries.push([user.uid, { name, email }]);
    }
    pageToken = page.pageToken;
  } while (pageToken);

  const members = Object.fromEntries(entries);
  // Leave headroom for Firestore's per-map-field and document overhead.
  if (Buffer.byteLength(JSON.stringify(members)) + entries.length * 32 > 900_000) {
    throw new Error("Student directory exceeds its Firestore document budget.");
  }
  const current = await directory.get();
  if (!isDeepStrictEqual(current.get("members"), members)) await directory.set({ members });
  return entries.length;
}

module.exports = { syncStudentDirectory };
