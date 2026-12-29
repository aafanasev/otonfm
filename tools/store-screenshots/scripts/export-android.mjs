// Exports the framed Play Store screenshots of the three Android decks, in every locale, to
// media/play-store-<versionName>/<locale>/<phone|tablet7|tablet10>/. Run with
// `npm run export:android`, which builds the editor first.
//
// The editor can only export the deck that is open, and only from the browser. So this opens each
// deck in headless Chromium and presses Export bundle. The project is served to the page from here
// and its saves are dropped, because the editor autosaves over app-store-screenshots.json.
import { spawn } from "node:child_process";
import { mkdir, readFile, writeFile } from "node:fs/promises";
import path from "node:path";
import JSZip from "jszip";
import { chromium } from "playwright";

const PORT = 3123;
const ORIGIN = `http://localhost:${PORT}`;
const EXPORT_TIMEOUT_MS = 180_000;
const DECKS = ["android", "android-7", "android-10"];

const editorDir = path.resolve(import.meta.dirname, "..");
const repoDir = path.resolve(editorDir, "../..");

const project = JSON.parse(await readFile(path.join(editorDir, "app-store-screenshots.json"), "utf8"));
const gradle = await readFile(path.join(repoDir, "app/build.gradle.kts"), "utf8");
const version = gradle.match(/versionName = "(.+)"/)[1];
const outDir = path.join(repoDir, `media/play-store-${version}`);

const server = spawn(process.execPath, ["node_modules/next/dist/bin/next", "start", "-p", `${PORT}`], {
  cwd: editorDir,
  stdio: ["ignore", "ignore", "inherit"],
});
let browser;
try {
  await waitForServer();
  browser = await chromium.launch();
  for (const deck of DECKS) await save(deck, await exportDeck(deck));
  console.log(`Exported to ${path.relative(process.cwd(), outDir)}`);
} finally {
  await browser?.close();
  server.kill();
}

async function waitForServer() {
  for (let attempt = 0; attempt < 60; attempt++) {
    // Another program on the port would answer in the server's place.
    if (server.exitCode !== null) throw new Error("The editor didn't start");
    if (await fetch(ORIGIN).then((response) => response.ok, () => false)) return;
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  throw new Error("The editor didn't answer in 30 s");
}

/** Presses Export bundle on [deck] and returns the zip. Fails if the editor warns about anything. */
async function exportDeck(deck) {
  const page = await browser.newPage();
  await page.route("**/api/project", (route) =>
    route.fulfill({
      json: { ok: true, state: { ...project, device: deck, orientation: "portrait" } },
      headers: { etag: '"export"' },
    }),
  );
  await page.goto(ORIGIN);

  // The editor reports the result in a toast: success, or an error with no download.
  const toast = (type) => page.locator(`[data-sonner-toast][data-type="${type}"]`);
  const download = page.waitForEvent("download", { timeout: EXPORT_TIMEOUT_MS });
  download.catch(() => {}); // Reported below, as the toast that explains it.
  await page.getByRole("button", { name: "Export bundle", exact: true }).click();
  await toast("success").or(toast("error")).first().waitFor({ timeout: EXPORT_TIMEOUT_MS });
  const problems = [...(await toast("error").allInnerTexts()), ...(await toast("warning").allInnerTexts())];
  if (problems.length) throw new Error(`${deck}: ${problems.join("\n")}`);

  const zip = await JSZip.loadAsync(await readFile(await (await download).path()));
  await page.close();
  return zip;
}

/** Writes the PNGs in [zip], named after the captures they show instead of their layouts. */
async function save(deck, zip) {
  for (const file of Object.values(zip.files).filter((entry) => !entry.dir)) {
    // android/<deck>/<width>x<height>/<locale>/<number>-<layout>.png
    const [, , , locale, name] = file.name.split("/");
    const slide = project.slidesByDevice[deck][parseInt(name, 10) - 1];
    // /screenshots/android/<device>/{locale}/<capture>.png
    const [, , , device, , capture] = slide.screenshot.split("/");
    const target = path.join(outDir, locale, device, capture);
    await mkdir(path.dirname(target), { recursive: true });
    await writeFile(target, await file.async("nodebuffer"));
  }
}
