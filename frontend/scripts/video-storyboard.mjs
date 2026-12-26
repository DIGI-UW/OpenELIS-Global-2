// video-storyboard — one walkthrough video from browser clips, screen
// recordings and cards, in the look of the evidence clips.
//
// A walkthrough that leaves the browser (a vendor program on a remote desktop,
// a terminal) is recorded in pieces. A storyboard file lists them in order;
// this script captions and masks each piece, cuts its still stretches like the
// evidence clips, and joins them into one video and one clip per chapter. A
// screen that cannot be recorded is shown as a series of screenshots.
//
// Usage:
//   node scripts/video-storyboard.mjs devices
//   node scripts/video-storyboard.mjs capture --out <file.mkv> [--screen <n>] [--region <x,y,w,h>]
//   node scripts/video-storyboard.mjs assemble --storyboard <file.json> --out <dir>
//
// devices lists the screens ffmpeg can record. capture records one screen, or
// the region of it given in screen pixels, until stopped with Ctrl-C.
//
// The storyboard is JSON. Paths in it are relative to the file:
//
//   { "frame": { "width": 1280, "height": 800 },
//     "chapters": [
//       { "title": "Install the Bridge", "segments": [
//         { "card": { "eyebrow": "Chapter 3", "title": "Install the Bridge",
//                     "subtitle": "On the lab computer", "bullets": ["..."] },
//           "seconds": 3 },
//         { "card": { "html": "cards/network.html" }, "seconds": 8 },
//         { "video": "raw/install.mkv", "from": 2.5, "to": 61,
//           "captions": [ { "from": 0, "to": 6, "text": "..." } ],
//           "masks": [ { "x": 40, "y": 300, "w": 420, "h": 30, "from": 10, "to": 20 } ],
//           "keepStills": false },
//         { "image": "shots/settings.png", "seconds": 5,
//           "crop": { "x": 180, "y": 120, "w": 820, "h": 550 },
//           "captions": [ { "text": "..." } ] } ] } ] }
//
// Caption and mask times are seconds from the piece's "from". Mask boxes are
// in the recording's own pixels; "from" and "to" are optional and default to
// the whole piece. A browser clip that already carries its captions needs
// neither. "keepStills": true leaves still stretches in, for a piece that is
// a deliberate pause. An image piece holds one screenshot for its seconds;
// "crop", in the source's pixels, keeps only that part of a recording or
// screenshot; mask boxes are then in the cropped picture's pixels.
//
// Writes <out>/walkthrough.mp4 and <out>/chapters/<nn>-<title>.mp4.
// Requires ffmpeg on PATH and the Playwright browser (npm run pw:install).

import { execFileSync, spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { chromium } from "@playwright/test";
import { H264, stillCutFilter } from "./lib/video-stills.mjs";

const FPS = 25;
const BACKGROUND = "#161616";
const ACCENT = "#0f62fe";
const PLEX = path.resolve(
  path.dirname(new URL(import.meta.url).pathname),
  "../node_modules/@ibm/plex-sans/fonts/complete/woff2",
);

function fail(message) {
  console.error(`video-storyboard: ${message}`);
  process.exit(1);
}

function option(args, name) {
  const at = args.indexOf(`--${name}`);
  return at >= 0 ? args[at + 1] : undefined;
}

function ffmpeg(args) {
  execFileSync(
    "ffmpeg",
    ["-y", "-hide_banner", "-loglevel", "error", ...args],
    {
      stdio: ["ignore", "inherit", "inherit"],
    },
  );
}

function slug(text) {
  return text
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-|-$/g, "")
    .slice(0, 60);
}

const fontFaces = `
  @font-face { font-family: "IBM Plex Sans"; font-weight: 400;
    src: url("${pathToFileURL(path.join(PLEX, "IBMPlexSans-Regular.woff2"))}"); }
  @font-face { font-family: "IBM Plex Sans"; font-weight: 600;
    src: url("${pathToFileURL(path.join(PLEX, "IBMPlexSans-SemiBold.woff2"))}"); }
  html, body { margin: 0; background: transparent; }`;

const escape = (text) =>
  String(text).replace(
    /[&<>"]/g,
    (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c],
  );

// The caption box of playwright/helpers/title-card.ts showCaption.
const captionHtml = (text) => `<!doctype html><style>${fontFaces}
  #caption { position: fixed; bottom: 28px; left: 50%; transform: translateX(-50%);
    max-width: 72%; background: rgba(22,22,22,0.9); color: #f4f4f4;
    font-family: "IBM Plex Sans", Arial, sans-serif; font-size: 19px; line-height: 1.4;
    text-align: center; padding: 10px 22px; border-left: 4px solid ${ACCENT};
    border-radius: 4px; box-shadow: 0 4px 12px rgba(0,0,0,0.35); }
  </style><div id="caption">${escape(text)}</div>`;

// The title card of playwright/helpers/title-card.ts showTitleCard, with an optional list.
const cardHtml = ({
  eyebrow,
  title,
  subtitle,
  bullets = [],
}) => `<!doctype html><style>${fontFaces}
  body { background: ${BACKGROUND}; }
  #card { position: fixed; inset: 0; display: flex; flex-direction: column;
    justify-content: center; align-items: flex-start; box-sizing: border-box;
    padding: 0 64px; background: ${BACKGROUND}; color: #f4f4f4;
    border-left: 6px solid ${ACCENT}; font-family: "IBM Plex Sans", Arial, sans-serif; }
  .eyebrow { font-size: 0.95rem; font-weight: 600; color: ${ACCENT}; margin: 0 0 0.75rem; }
  h1 { font-size: 2.25rem; font-weight: 600; line-height: 1.2; margin: 0; max-width: 860px; }
  .subtitle { font-size: 1.25rem; line-height: 1.5; color: #c6c6c6; margin: 1rem 0 0; max-width: 860px; }
  ul { margin: 1.5rem 0 0; padding-left: 1.4rem; max-width: 900px; }
  li { font-size: 1.2rem; line-height: 1.5; color: #e0e0e0; margin: 0.35rem 0; }
  </style><div id="card">
  ${eyebrow ? `<p class="eyebrow">${escape(eyebrow)}</p>` : ""}
  <h1>${escape(title || "")}</h1>
  ${subtitle ? `<p class="subtitle">${escape(subtitle)}</p>` : ""}
  ${bullets.length ? `<ul>${bullets.map((b) => `<li>${escape(b)}</li>`).join("")}</ul>` : ""}
  </div>`;

async function renderPng(browser, frame, html, target, transparent) {
  const page = await browser.newPage({ viewport: frame });
  await page.setContent(html, { waitUntil: "load" });
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: target, omitBackground: transparent });
  await page.close();
}

async function renderCardFile(browser, frame, file, target) {
  const page = await browser.newPage({ viewport: frame });
  await page.goto(pathToFileURL(file).href, { waitUntil: "load" });
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: target });
  await page.close();
}

const fitToFrame = ({ width, height }) =>
  `scale=${width}:${height}:force_original_aspect_ratio=decrease,` +
  `pad=${width}:${height}:(ow-iw)/2:(oh-ih)/2:color=${BACKGROUND.replace("#", "0x")},setsar=1`;

const between = (item) =>
  item.from === undefined && item.to === undefined
    ? ""
    : `:enable='between(t,${item.from ?? 0},${item.to ?? 1e6})'`;

async function cardSegment(browser, frame, base, segment, work, target) {
  const png = path.join(work, `${path.basename(target, ".mp4")}.png`);
  if (segment.card.html) {
    await renderCardFile(
      browser,
      frame,
      path.resolve(base, segment.card.html),
      png,
    );
  } else {
    await renderPng(browser, frame, cardHtml(segment.card), png, false);
  }
  ffmpeg([
    "-loop",
    "1",
    "-framerate",
    String(FPS),
    "-t",
    String(segment.seconds ?? 4),
    "-i",
    png,
    "-vf",
    `fps=${FPS},format=yuv420p`,
    ...H264,
    target,
  ]);
}

async function videoSegment(browser, frame, base, segment, work, target) {
  const file = segment.video ?? segment.image;
  const source = path.resolve(base, file);
  if (!fs.existsSync(source)) fail(`missing recording ${file}`);
  const captions = segment.captions ?? [];
  const inputs = segment.image
    ? [
        "-loop",
        "1",
        "-framerate",
        String(FPS),
        "-t",
        String(segment.seconds ?? 4),
      ]
    : ["-ss", String(segment.from ?? 0)];
  if (!segment.image && segment.to !== undefined)
    inputs.push("-to", String(segment.to));
  inputs.push("-i", source);
  const pngs = [];
  for (const [i, caption] of captions.entries()) {
    const png = path.join(
      work,
      `${path.basename(target, ".mp4")}-caption-${i}.png`,
    );
    await renderPng(browser, frame, captionHtml(caption.text), png, true);
    pngs.push(png);
    inputs.push("-i", png);
  }
  const masks = (segment.masks ?? [])
    .map(
      (m) =>
        `drawbox=x=${m.x}:y=${m.y}:w=${m.w}:h=${m.h}:color=${BACKGROUND.replace("#", "0x")}:t=fill${between(m)}`,
    )
    .join(",");
  const { crop } = segment;
  const cropped = crop ? `,crop=${crop.w}:${crop.h}:${crop.x}:${crop.y}` : "";
  let graph = `[0:v]setpts=PTS-STARTPTS,fps=${FPS}${cropped}${masks ? `,${masks}` : ""},${fitToFrame(frame)}[v0]`;
  captions.forEach((caption, i) => {
    graph += `;[v${i}][${i + 1}:v]overlay=0:0${between(caption)}[v${i + 1}]`;
  });
  const captioned = path.join(
    work,
    `${path.basename(target, ".mp4")}-captioned.mp4`,
  );
  ffmpeg([
    ...inputs,
    "-filter_complex",
    graph,
    "-map",
    `[v${captions.length}]`,
    ...H264,
    captioned,
  ]);
  if (segment.keepStills || segment.image) {
    fs.renameSync(captioned, target);
    return;
  }
  const { filter } = stillCutFilter(captioned);
  ffmpeg(["-i", captioned, "-vf", filter, ...H264, target]);
}

function join(parts, target, work) {
  const list = path.join(work, `${path.basename(target, ".mp4")}.txt`);
  fs.writeFileSync(
    list,
    parts.map((p) => `file '${p.replace(/'/g, "'\\''")}'`).join("\n"),
  );
  ffmpeg([
    "-f",
    "concat",
    "-safe",
    "0",
    "-i",
    list,
    "-c",
    "copy",
    "-movflags",
    "+faststart",
    target,
  ]);
}

async function assemble(args) {
  const storyboardFile = option(args, "storyboard");
  const out = option(args, "out");
  if (!storyboardFile || !out) fail("assemble needs --storyboard and --out");
  const storyboard = JSON.parse(fs.readFileSync(storyboardFile, "utf8"));
  const base = path.dirname(path.resolve(storyboardFile));
  const frame = storyboard.frame ?? { width: 1280, height: 800 };
  const work = path.join(out, "work");
  fs.mkdirSync(path.join(out, "chapters"), { recursive: true });
  fs.mkdirSync(work, { recursive: true });
  const browser = await chromium.launch();
  const chapters = [];
  try {
    for (const [c, chapter] of storyboard.chapters.entries()) {
      const parts = [];
      for (const [s, segment] of chapter.segments.entries()) {
        const target = path.join(
          work,
          `${String(c + 1).padStart(2, "0")}-${String(s + 1).padStart(2, "0")}.mp4`,
        );
        if (segment.card)
          await cardSegment(browser, frame, base, segment, work, target);
        else if (segment.video || segment.image)
          await videoSegment(browser, frame, base, segment, work, target);
        else
          fail(
            `chapter ${c + 1} piece ${s + 1} is not a card, a video or an image`,
          );
        parts.push(target);
      }
      const clip = path.join(
        out,
        "chapters",
        `${String(c + 1).padStart(2, "0")}-${slug(chapter.title)}.mp4`,
      );
      join(parts, clip, work);
      chapters.push(clip);
      console.log(`chapter ${c + 1}: ${clip}`);
    }
  } finally {
    await browser.close();
  }
  const walkthrough = path.join(out, "walkthrough.mp4");
  join(chapters, walkthrough, work);
  console.log(`walkthrough: ${walkthrough}`);
}

function devices() {
  const run = spawn(
    "ffmpeg",
    ["-hide_banner", "-f", "avfoundation", "-list_devices", "true", "-i", ""],
    {
      stdio: ["ignore", "ignore", "pipe"],
    },
  );
  run.stderr.on("data", (chunk) => {
    for (const line of String(chunk).split("\n"))
      if (/\[\d+\]/.test(line)) console.log(line.replace(/^.*\] /, ""));
  });
}

function capture(args) {
  const out = option(args, "out");
  if (!out) fail("capture needs --out");
  const screen = option(args, "screen") ?? "Capture screen 0";
  const region = option(args, "region");
  const filters = [`fps=${FPS}`];
  if (region) {
    const [x, y, w, h] = region.split(",").map(Number);
    if ([x, y, w, h].some((n) => !Number.isFinite(n)))
      fail("--region is x,y,w,h in screen pixels");
    filters.unshift(`crop=${w}:${h}:${x}:${y}`);
  }
  fs.mkdirSync(path.dirname(path.resolve(out)), { recursive: true });
  const run = spawn(
    "ffmpeg",
    [
      "-y",
      "-hide_banner",
      "-loglevel",
      "error",
      "-f",
      "avfoundation",
      "-capture_cursor",
      "1",
      "-framerate",
      "30",
      "-i",
      `${screen}:none`,
      "-vf",
      filters.join(","),
      "-c:v",
      "libx264",
      "-preset",
      "ultrafast",
      "-crf",
      "18",
      "-pix_fmt",
      "yuv420p",
      out,
    ],
    { stdio: ["pipe", "inherit", "inherit"] },
  );
  console.log(
    `recording ${screen}${region ? ` region ${region}` : ""} to ${out}; Ctrl-C stops`,
  );
  process.on("SIGINT", () => run.stdin.write("q"));
  run.on("exit", (code) => process.exit(code ?? 0));
}

const [command, ...args] = process.argv.slice(2);
if (command === "assemble") await assemble(args);
else if (command === "capture") capture(args);
else if (command === "devices") devices();
else fail("use devices, capture or assemble");
