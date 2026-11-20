import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { readJson } from "./lib/schema.mjs";
import { renderApple, renderPlay, renderXcprivacy } from "./lib/render.mjs";

const repo = join(dirname(fileURLToPath(import.meta.url)), "..");
const args = process.argv.slice(2);
const flag = (n) => args.includes(`--${n}`);
const value = (n) => {
  const i = args.indexOf(`--${n}`);
  return i >= 0 ? args[i + 1] : undefined;
};

if (flag("help") || !value("platform")) {
  console.log("usage: node tools/privacy-answers.mjs --platform android|ios [--touch] [--a11y] [--ra-q] [--loc] [--account] [--inline] [--child] [--no-integrity] [--xcprivacy]");
  process.exit(value("platform") ? 0 : 1);
}
const platform = value("platform");
if (!["android", "ios"].includes(platform)) {
  console.error("platform must be android or ios");
  process.exit(1);
}
const opts = {
  platform,
  child: flag("child"),
  integrity: !flag("no-integrity"),
  modules: { touch: flag("touch"), a11y: flag("a11y"), ra_q: flag("ra-q"), loc: flag("loc"), account: flag("account"), inline: flag("inline") },
};
const map = readJson(join(repo, "protocol", "data-map", "data-map.json"));
if (flag("xcprivacy")) process.stdout.write(renderXcprivacy(map, opts));
else process.stdout.write(platform === "android" ? renderPlay(map, opts) : renderApple(map, opts));
