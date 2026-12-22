// 把仓库根目录的单文件前端同步到 Capacitor 的 webDir。
// 源文件是 index.html / manifest.webmanifest / sw.js，都是线上部署用的同一份，
// 这里只做拷贝，避免出现"改了一份忘了另一份"的问题。
import { copyFile, mkdir } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const out = join(root, "www");
const files = ["index.html", "manifest.webmanifest", "sw.js"];

await mkdir(out, { recursive: true });
for (const f of files) {
  await copyFile(join(root, f), join(out, f));
  console.log("copied " + f + " -> www/" + f);
}
