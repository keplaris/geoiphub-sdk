import { readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join, relative, resolve, sep } from "node:path";

export const DIALECT = "https://json-schema.org/draft/2020-12/schema";
export const ID_BASE = "https://geoiphub.com/schemas/sdk/1/";

const ANNOTATIONS = new Set(["$schema", "$id", "$comment", "$defs", "title", "description", "examples", "default", "deprecated", "format"]);
const ASSERTIONS = new Set([
  "$ref", "type", "enum", "const", "properties", "required", "additionalProperties", "patternProperties",
  "propertyNames", "minProperties", "maxProperties", "items", "minItems", "maxItems", "uniqueItems",
  "minLength", "maxLength", "pattern", "minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum",
  "oneOf", "anyOf", "allOf", "not", "if", "then", "else", "dependentRequired", "x-maxBytes",
]);

export function walkFiles(dir, suffix) {
  const out = [];
  for (const name of readdirSync(dir).sort()) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) out.push(...walkFiles(p, suffix));
    else if (p.endsWith(suffix)) out.push(p);
  }
  return out;
}

export function readJson(file) {
  return JSON.parse(readFileSync(file, "utf8"));
}

export function deepEqual(a, b) {
  if (a === b) return true;
  if (typeof a !== typeof b || a === null || b === null || typeof a !== "object") return false;
  if (Array.isArray(a) !== Array.isArray(b)) return false;
  if (Array.isArray(a)) return a.length === b.length && a.every((x, i) => deepEqual(x, b[i]));
  const ka = Object.keys(a).sort();
  const kb = Object.keys(b).sort();
  return deepEqual(ka, kb) && ka.every((k) => deepEqual(a[k], b[k]));
}

function typeOf(v) {
  if (v === null) return "null";
  if (Array.isArray(v)) return "array";
  if (typeof v === "number") return Number.isInteger(v) ? "integer" : "number";
  return typeof v;
}

function typeMatches(v, t) {
  const actual = typeOf(v);
  if (t === "number") return actual === "number" || actual === "integer";
  return actual === t;
}

function pointer(doc, ptr) {
  if (!ptr || ptr === "/") return doc;
  let cur = doc;
  for (const raw of ptr.replace(/^\//, "").split("/")) {
    const k = decodeURIComponent(raw).replace(/~1/g, "/").replace(/~0/g, "~");
    if (cur === null || typeof cur !== "object" || !(k in cur)) return undefined;
    cur = cur[k];
  }
  return cur;
}

export class SchemaSet {
  constructor(root) {
    this.root = resolve(root);
    this.docs = new Map();
    this.problems = [];
    for (const f of walkFiles(this.root, ".schema.json")) {
      try {
        this.docs.set(f, readJson(f));
      } catch (e) {
        this.problems.push(`${this.rel(f)}: not valid JSON (${e.message})`);
      }
    }
    for (const [f, doc] of this.docs) this.lint(f, doc);
  }

  rel(f) {
    return relative(this.root, f).split(sep).join("/");
  }

  lint(file, doc) {
    const name = this.rel(file);
    if (doc.$schema !== DIALECT) this.problems.push(`${name}: $schema must be ${DIALECT}`);
    const want = ID_BASE + name;
    if (doc.$id !== want) this.problems.push(`${name}: $id must be ${want}`);
    const visit = (node, at) => {
      if (typeof node === "boolean") return;
      if (node === null || typeof node !== "object" || Array.isArray(node)) {
        this.problems.push(`${name}${at}: a schema must be an object or a boolean`);
        return;
      }
      for (const k of Object.keys(node)) {
        if (!ANNOTATIONS.has(k) && !ASSERTIONS.has(k)) this.problems.push(`${name}${at}: unsupported keyword ${k}`);
      }
      if (node.$ref !== undefined) {
        try {
          this.resolveRef(file, node.$ref);
        } catch (e) {
          this.problems.push(`${name}${at}: ${e.message}`);
        }
      }
      if (node.pattern !== undefined) {
        try {
          new RegExp(node.pattern, "u");
        } catch (e) {
          this.problems.push(`${name}${at}: bad pattern (${e.message})`);
        }
      }
      for (const k of ["properties", "patternProperties", "$defs"]) {
        if (node[k]) for (const [p, s] of Object.entries(node[k])) visit(s, `${at}/${k}/${p}`);
      }
      for (const k of ["oneOf", "anyOf", "allOf"]) {
        if (node[k]) node[k].forEach((s, i) => visit(s, `${at}/${k}/${i}`));
      }
      for (const k of ["additionalProperties", "propertyNames", "items", "not", "if", "then", "else"]) {
        if (node[k] !== undefined && typeof node[k] !== "boolean") visit(node[k], `${at}/${k}`);
      }
    };
    visit(doc, "");
  }

  resolveRef(fromFile, ref) {
    const [filePart, ptr = ""] = ref.split("#");
    const target = filePart ? resolve(dirname(fromFile), filePart) : fromFile;
    const doc = this.docs.get(target);
    if (!doc) throw new Error(`$ref ${ref}: no schema file ${relative(this.root, target)}`);
    const node = pointer(doc, ptr);
    if (node === undefined) throw new Error(`$ref ${ref}: pointer not found`);
    return { file: target, node };
  }

  schemaFor(ref) {
    const [filePart, ptr = ""] = ref.split("#");
    const file = resolve(this.root, filePart);
    const doc = this.docs.get(file);
    if (!doc) throw new Error(`no schema ${filePart}`);
    const node = pointer(doc, ptr);
    if (node === undefined) throw new Error(`no pointer ${ref}`);
    return { file, node };
  }

  validate(ref, data, { lenient = false } = {}) {
    const { file, node } = this.schemaFor(ref);
    const errors = [];
    this.check(node, data, file, "", errors, lenient);
    return errors;
  }

  check(s, v, file, path, errors, lenient) {
    if (s === true) return;
    if (s === false) {
      errors.push(`${path || "/"}: not allowed`);
      return;
    }
    const err = (m) => errors.push(`${path || "/"}: ${m}`);
    if (s.$ref !== undefined) {
      const r = this.resolveRef(file, s.$ref);
      this.check(r.node, v, r.file, path, errors, lenient);
    }
    if (s.type !== undefined) {
      const types = Array.isArray(s.type) ? s.type : [s.type];
      if (!types.some((t) => typeMatches(v, t))) err(`expected ${types.join("|")}, got ${typeOf(v)}`);
    }
    if (s.enum !== undefined && !s.enum.some((e) => deepEqual(e, v))) err(`not one of ${JSON.stringify(s.enum)}`);
    if (s.const !== undefined && !deepEqual(s.const, v)) err(`must be ${JSON.stringify(s.const)}`);
    if (s["x-maxBytes"] !== undefined && Buffer.byteLength(JSON.stringify(v), "utf8") > s["x-maxBytes"]) err(`larger than ${s["x-maxBytes"]} bytes`);

    if (typeof v === "string") {
      const len = [...v].length;
      if (s.minLength !== undefined && len < s.minLength) err(`shorter than ${s.minLength}`);
      if (s.maxLength !== undefined && len > s.maxLength) err(`longer than ${s.maxLength}`);
      if (s.pattern !== undefined && !new RegExp(s.pattern, "u").test(v)) err(`does not match ${s.pattern}`);
    }
    if (typeof v === "number") {
      if (s.minimum !== undefined && v < s.minimum) err(`below ${s.minimum}`);
      if (s.maximum !== undefined && v > s.maximum) err(`above ${s.maximum}`);
      if (s.exclusiveMinimum !== undefined && v <= s.exclusiveMinimum) err(`not above ${s.exclusiveMinimum}`);
      if (s.exclusiveMaximum !== undefined && v >= s.exclusiveMaximum) err(`not below ${s.exclusiveMaximum}`);
    }
    if (Array.isArray(v)) {
      if (s.minItems !== undefined && v.length < s.minItems) err(`fewer than ${s.minItems} items`);
      if (s.maxItems !== undefined && v.length > s.maxItems) err(`more than ${s.maxItems} items`);
      if (s.uniqueItems && v.some((x, i) => v.findIndex((y) => deepEqual(x, y)) !== i)) err("items not unique");
      if (s.items !== undefined) v.forEach((x, i) => this.check(s.items, x, file, `${path}/${i}`, errors, lenient));
    }
    if (v !== null && typeof v === "object" && !Array.isArray(v)) {
      const keys = Object.keys(v);
      if (s.required) for (const k of s.required) if (!(k in v)) err(`missing ${k}`);
      if (s.minProperties !== undefined && keys.length < s.minProperties) err(`fewer than ${s.minProperties} properties`);
      if (s.maxProperties !== undefined && keys.length > s.maxProperties) err(`more than ${s.maxProperties} properties`);
      if (s.dependentRequired) {
        for (const [k, deps] of Object.entries(s.dependentRequired)) if (k in v) for (const d of deps) if (!(d in v)) err(`${k} needs ${d}`);
      }
      const props = s.properties || {};
      const pats = Object.entries(s.patternProperties || {}).map(([p, ps]) => [new RegExp(p, "u"), ps]);
      for (const k of keys) {
        if (s.propertyNames !== undefined) this.check(s.propertyNames, k, file, `${path}/${k}`, errors, lenient);
        let matched = false;
        if (k in props) {
          matched = true;
          this.check(props[k], v[k], file, `${path}/${k}`, errors, lenient);
        }
        for (const [re, ps] of pats) {
          if (re.test(k)) {
            matched = true;
            this.check(ps, v[k], file, `${path}/${k}`, errors, lenient);
          }
        }
        if (!matched && s.additionalProperties !== undefined) {
          if (s.additionalProperties === false) {
            if (!lenient) err(`unknown property ${k}`);
          } else {
            this.check(s.additionalProperties, v[k], file, `${path}/${k}`, errors, lenient);
          }
        }
      }
    }
    if (s.allOf) for (const sub of s.allOf) this.check(sub, v, file, path, errors, lenient);
    if (s.anyOf) {
      const results = s.anyOf.map((sub) => this.sub(sub, v, file, path, lenient));
      if (!results.some((r) => r.length === 0)) err(`matches none of anyOf (${results.map((r) => r[0]).join(" | ")})`);
    }
    if (s.oneOf) {
      const results = s.oneOf.map((sub) => this.sub(sub, v, file, path, lenient));
      const ok = results.filter((r) => r.length === 0).length;
      if (ok !== 1) err(ok === 0 ? `matches none of oneOf (${bestOf(results)})` : `matches ${ok} branches of oneOf`);
    }
    if (s.not !== undefined && this.sub(s.not, v, file, path, lenient).length === 0) err("matches a forbidden schema");
    if (s.if !== undefined) {
      const pass = this.sub(s.if, v, file, path, lenient).length === 0;
      if (pass && s.then !== undefined) this.check(s.then, v, file, path, errors, lenient);
      if (!pass && s.else !== undefined) this.check(s.else, v, file, path, errors, lenient);
    }
  }

  sub(s, v, file, path, lenient) {
    const e = [];
    this.check(s, v, file, path, e, lenient);
    return e;
  }
}

function bestOf(results) {
  const best = results.reduce((a, b) => (b.length < a.length ? b : a));
  return best.slice(0, 3).join("; ");
}
