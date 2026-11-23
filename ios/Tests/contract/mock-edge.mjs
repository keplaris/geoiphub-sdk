import { createServer } from "node:http";
import { createHash, randomBytes, randomUUID } from "node:crypto";

const port = Number(process.argv[2] || 8787);
const noWs = process.argv.includes("--no-ws");
const httpDelay = 150;
const log = [];
const token = (typ) => {
  const b = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
  return `${b({ alg: "EdDSA", kid: "test-2026-11-a", typ })}.${b({ iss: "https://s.geoiphub.com" })}.${randomBytes(64).toString("base64url")}`;
};

function answer(m, state) {
  const now = Date.now();
  const out = [];
  switch (m.t) {
    case "hello":
      if (!/^ak_(test_)?[A-Za-z0-9_-]{24}$/.test(m.sk) || m.app?.platform !== "ios") return [{ t: "err", code: "bad_website" }];
      state.sid = m.sid || state.sid || randomUUID();
      out.push({ t: "welcome", sid: state.sid, nonce: randomBytes(16).toString("base64url"), st: now });
      if (m.cfgv !== 7) out.push({ t: "cfg", ver: 7, ttl_s: 600, enf: "enforce", stun: [{ h: "localhost", p: 3478, own: true }], dns: { zone: "d.invalid" }, dual: { v4: "v4.invalid", v6: "v6.invalid" } });
      if (!noWs) out.push({ t: "ping", n: 1, st: now });
      if (m.sid) out.push({ t: "decision", a: "allow", da: "allow", m: "enforce", v: "allow" });
      break;
    case "fp":
      if (!state.decided) {
        state.decided = true;
        out.push({ t: "decision", a: "allow", da: "allow", m: "enforce", v: "allow" });
      }
      break;
    case "check":
      if (m.action === "test_block") out.push({ t: "verdict", id: m.id, a: "block", da: "block", m: "enforce", v: "block", s: 91, sr: "high", ag: "none", token: token("gh-verdict+jwt"), exp: Math.floor(now / 1000) + 120 });
      else if (m.action !== "test_timeout") out.push({ t: "verdict", id: m.id, a: "allow", da: "allow", m: "enforce", v: "allow", s: 5, sr: "none", ag: "none", token: token("gh-verdict+jwt"), exp: Math.floor(now / 1000) + 120 });
      break;
    case "poll":
      if (state.decided) out.push({ t: "decision", a: "allow", da: "allow", m: "enforce", v: "allow" });
      break;
    case "link":
      out.push({ t: "link", id: m.id, token: token("gh-link+jwt"), exp: Math.floor(now / 1000) + 60 });
      break;
    case "inline":
      out.push({ t: "inline", id: m.id, token: token("gh-inline+jwt"), exp: Math.floor(now / 1000) + 300 });
      break;
  }
  return out;
}

function frame(text) {
  const p = Buffer.from(text);
  const h = p.length < 126 ? Buffer.from([0x81, p.length]) : p.length < 65536 ? Buffer.from([0x81, 126, p.length >> 8, p.length & 255]) : null;
  return Buffer.concat([h, p]);
}

const server = createServer((req, res) => {
  if (req.method === "GET" && req.url.startsWith("/log")) {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(JSON.stringify(log));
    return;
  }
  if (req.method === "POST" && req.url.startsWith("/v1/e")) {
    let body = "";
    req.on("data", (c) => (body += c));
    req.on("end", () => {
      const b = JSON.parse(body);
      server.httpStates ||= new Map();
      const key = b.sid || "new:" + randomUUID();
      const state = server.httpStates.get(key) || { held: new Map() };
      const msgs = [];
      let poll = null;
      for (const m of b.msgs) {
        log.push({ via: "http", m });
        if (m.t === "poll") { poll = m; continue; }
        for (const r of answer(m, state)) {
          if (r.t === "decision") state.decision = { r, at: Date.now() + httpDelay };
          else if (r.id) state.held.set(r.id, { r, at: Date.now() + httpDelay });
          else msgs.push(r);
        }
      }
      if (state.sid) server.httpStates.set(state.sid, state);
      const reply = () => {
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify({ msgs }));
      };
      if (!poll) return reply();
      const ids = poll.ids || [];
      const until = Date.now() + Math.min(2000, poll.w || 0);
      const ready = (x) => x && x.at <= Date.now();
      const tick = () => {
        const done = ready(state.decision) && ids.every((id) => ready(state.held.get(id)));
        if (!done && Date.now() < until) return setTimeout(tick, 20);
        if (ready(state.decision)) msgs.push(state.decision.r);
        for (const id of ids) {
          const h = state.held.get(id);
          if (ready(h)) { msgs.push(h.r); state.held.delete(id); }
        }
        reply();
      };
      tick();
    });
    return;
  }
  res.writeHead(404);
  res.end();
});

server.on("upgrade", (req, socket) => {
  if (noWs || !req.url.startsWith("/v1/c")) {
    socket.end("HTTP/1.1 403 Forbidden\r\n\r\n");
    return;
  }
  const accept = createHash("sha1").update(req.headers["sec-websocket-key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest("base64");
  socket.write(`HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${accept}\r\n\r\n`);
  const state = {};
  let buf = Buffer.alloc(0);
  socket.on("data", (d) => {
    buf = Buffer.concat([buf, d]);
    while (buf.length >= 2) {
      const op = buf[0] & 15;
      let len = buf[1] & 127;
      let off = 2;
      if (len === 126) { len = buf.readUInt16BE(2); off = 4; } else if (len === 127) { len = Number(buf.readBigUInt64BE(2)); off = 10; }
      if (buf.length < off + 4 + len) return;
      const mask = buf.subarray(off, off + 4);
      const p = Buffer.from(buf.subarray(off + 4, off + 4 + len));
      for (let i = 0; i < p.length; i++) p[i] ^= mask[i % 4];
      buf = buf.subarray(off + 4 + len);
      if (op === 8) { socket.end(); return; }
      if (op === 9) { socket.write(Buffer.from([0x8a, 0])); continue; }
      if (op !== 1) continue;
      const m = JSON.parse(p.toString());
      log.push({ via: "ws", m });
      for (const r of answer(m, state)) socket.write(frame(JSON.stringify(r)));
    }
  });
  socket.on("error", () => {});
});

server.listen(port, "127.0.0.1", () => console.log(`mock edge on ${port}${noWs ? " (http only)" : ""}`));
