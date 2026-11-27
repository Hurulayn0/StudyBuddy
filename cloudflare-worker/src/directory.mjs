import { afterDoc, ascending, create, filter, lastId, patch, requireVersion } from "./firestore.mjs";
import { GoogleError, hash } from "./google.mjs";

// Reconcile the same Firestore profiles and active Auth users as the desktop sender.
// Replace the snapshot only after all pages succeed.
export async function syncDirectory(db, getAccounts) {
  const name = db.name("directories/students");
  const existing = (await db.read([name], { mask: ["cloudDirectoryHash"] })).documents.get(name);
  const entries = [];
  let cursor;
  do {
    if (db.requests.used > 40) throw new GoogleError("Directory", "SNAPSHOT_SUBREQUEST_BUDGET");
    const profiles = await db.query(db.root, "users", {
      where: filter("role", "EQUAL", "student"),
      select: { fields: [{ fieldPath: "name" }, { fieldPath: "displayName" }] },
      orderBy: [ascending("__name__")], limit: 50,
      ...(cursor ? { startAt: afterDoc(cursor) } : {}),
    });
    if (!profiles.length) break;
    const accounts = await getAccounts(profiles.map(doc => lastId(doc.name)));
    const users = new Map(accounts.map(user => [user.localId, user]));
    for (const profile of profiles) {
      const uid = lastId(profile.name);
      const account = users.get(uid);
      if (!account || account.disabled) continue;
      const profileName = profile.data.displayName || profile.data.name;
      const name = account.displayName?.trim() || (typeof profileName === "string" && profileName.trim()) || "Student";
      entries.push([uid, { name, email: account.email || "" }]);
    }
    cursor = profiles.length === 50 ? profiles.at(-1).name : null;
  } while (cursor);

  const serialized = JSON.stringify(entries);
  if (new TextEncoder().encode(serialized).length + entries.length * 32 > 900_000) {
    throw new GoogleError("Directory", "SNAPSHOT_DOCUMENT_BUDGET");
  }
  const cloudDirectoryHash = await hash(serialized);
  if (existing?.data.cloudDirectoryHash === cloudDirectoryHash) return entries.length;
  const data = { members: Object.fromEntries(entries), cloudDirectoryHash };
  await db.commit([existing ? patch(name, data, { condition: requireVersion(existing) }) : create(name, data)]);
  return entries.length;
}

export const directoryAccounts = (requests, project, token) => async localId => {
  const result = await requests.post("FirebaseAuth",
    `https://identitytoolkit.googleapis.com/v1/projects/${project}/accounts:lookup`, { localId }, token);
  return result.users ?? [];
};
