// Prints each failed JUnit test as a GitHub Actions error annotation, so failures show on the check run itself.
// Usage: node tools/report-test-failures.mjs <dir with JUnit XML> [...more dirs]
import { readdirSync, readFileSync, existsSync } from "node:fs";
import { join } from "node:path";

const unescape = (s) => s.replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&#10;/g, " ").replace(/&amp;/g, "&");
let failures = 0;
for (const dir of process.argv.slice(2)) {
  if (!existsSync(dir)) continue;
  for (const f of readdirSync(dir).filter((n) => n.endsWith(".xml"))) {
    const xml = readFileSync(join(dir, f), "utf8");
    for (const m of xml.matchAll(/<testcase name="([^"]+)" classname="([^"]+)"[^>]*>\s*<(failure|error) message="([^"]*)"/g)) {
      failures++;
      const msg = unescape(m[4]).replace(/\s+/g, " ").slice(0, 600);
      console.log(`::error title=${m[2].split(".").pop()}.${m[1]}::${msg}`);
    }
  }
}
console.log(`${failures} failed test(s)`);
