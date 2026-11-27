function encode(value) {
  if (value === null) return { nullValue: null };
  if (value instanceof Date) return { timestampValue: value.toISOString() };
  if (typeof value === "string") return { stringValue: value };
  if (typeof value === "boolean") return { booleanValue: value };
  if (Number.isSafeInteger(value)) return { integerValue: String(value) };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(encode) } };
  return { mapValue: { fields: fields(value) } };
}

function fields(object) {
  return Object.fromEntries(Object.entries(object).map(([key, value]) => [key, encode(value)]));
}

function decode(value) {
  if ("timestampValue" in value) return value.timestampValue; // Keep nanoseconds in queue-generation keys.
  if ("integerValue" in value) return Number(value.integerValue);
  if ("mapValue" in value) return decodeFields(value.mapValue.fields);
  if ("arrayValue" in value) return (value.arrayValue.values ?? []).map(decode);
  return Object.values(value)[0];
}

function decodeFields(values = {}) {
  return Object.fromEntries(Object.entries(values).map(([key, value]) => [key, decode(value)]));
}

function doc(raw) {
  return { name: raw.name, version: raw.updateTime, data: decodeFields(raw.fields) };
}

export const lastId = name => name.split("/").at(-1);
export const fieldPath = (parent, key) => parent + ".`" + key.replaceAll("\\", "\\\\").replaceAll("`", "\\`") + "`";
export const filter = (fieldPath, op, value) => ({ fieldFilter: { field: { fieldPath }, op, value: encode(value) } });
export const and = (...filters) => ({ compositeFilter: { op: "AND", filters } });
export const ascending = fieldPath => ({ field: { fieldPath }, direction: "ASCENDING" });
export const afterDoc = name => ({ values: [{ referenceValue: name }], before: false });
export const requireVersion = entry => ({ updateTime: entry.version });
export const create = (name, data, timestamps = []) => ({
  update: { name, fields: fields(data) }, currentDocument: { exists: false },
  ...(timestamps.length ? { updateTransforms: transforms(timestamps) } : {}),
});
const transforms = timestamps => timestamps.map(fieldPath => ({ fieldPath, setToServerValue: "REQUEST_TIME" }));

export function patch(name, data, { remove = [], timestamps = [], condition } = {}) {
  return {
    update: { name, fields: fields(data) },
    updateMask: { fieldPaths: [...Object.keys(data), ...remove] },
    ...(timestamps.length ? { updateTransforms: transforms(timestamps) } : {}),
    currentDocument: condition ?? { exists: true },
  };
}

export class Firestore {
  constructor(requests, project, token, origin = "https://firestore.googleapis.com") {
    this.requests = requests;
    this.token = token;
    this.url = origin + "/v1/";
    this.root = `projects/${project}/databases/(default)/documents`;
  }

  name(path) {
    return this.root + "/" + path;
  }

  post(resource, method, body) {
    // The Firestore resource name in the JSON body stays unescaped.
    const path = resource.split("/").map(encodeURIComponent).join("/");
    return this.requests.post("Firestore", this.url + path + ":" + method, body, this.token);
  }

  async read(documents, { mask, transaction, start } = {}) {
    const rows = await this.post(this.root, "batchGet", {
      documents, ...(mask ? { mask: { fieldPaths: mask } } : {}),
      ...(start ? { newTransaction: { readWrite: {} } } : transaction ? { transaction } : {}),
    });
    return {
      documents: new Map(rows.filter(row => row.found).map(({ found }) => [found.name, doc(found)])),
      transaction: rows.find(row => row.transaction)?.transaction,
    };
  }

  async query(parent, collectionId, options, transaction) {
    const { group, ...query } = options;
    const rows = await this.post(parent, "runQuery", {
      structuredQuery: { from: [{ collectionId, ...(group ? { allDescendants: true } : {}) }], ...query },
      ...(transaction ? { transaction } : {}),
    });
    return rows.filter(row => row.document).map(row => doc(row.document));
  }

  commit(writes, transaction) {
    return this.post(this.root, "commit", { writes, ...(transaction ? { transaction } : {}) });
  }

  rollback(transaction) {
    return this.post(this.root, "rollback", { transaction });
  }

  batchWrite(writes) {
    return this.post(this.root, "batchWrite", { writes });
  }
}
