// The stretches of a recording in which nothing on screen changes, and the
// filter that cuts them down to a few seconds.

import { spawnSync } from "node:child_process";

const FPS = 25;
// A stretch with no change on screen for this long is a wait, not a pause to read.
const STILL_STRETCH_SECONDS = 4.5;
// Seconds of every still stretch that stay, so the caption over it can be read.
const KEEP_STILL_SECONDS = 3.5;
// Of 255: how far the most-changed pixel moves between two frames that differ on screen.
const CHANGED_PIXEL = 128;

/**
 * Intervals of STILL_STRETCH_SECONDS or more in which nothing on screen changes.
 * Playwright repeats the last frame while nothing paints, and the encoder's
 * periodic refresh of a repeated frame shifts every pixel a little. A frame
 * therefore counts as changed only when some pixel moves a lot, which also
 * holds for a change as small as a ticked box or a moving pointer.
 */
export function stillStretches(video) {
  const run = spawnSync(
    "ffmpeg",
    [
      "-hide_banner",
      "-loglevel",
      "error",
      "-i",
      video,
      "-vf",
      `fps=${FPS},tblend=all_mode=difference,signalstats,metadata=print:key=lavfi.signalstats.YMAX:file=-`,
      "-map",
      "0:v",
      "-f",
      "null",
      "-",
    ],
    { encoding: "utf8", maxBuffer: 256 * 1024 * 1024 },
  );
  if (run.status !== 0) throw new Error(run.stderr);
  const stretches = [];
  const close = (begin, end) => {
    if (begin !== null && end - begin >= STILL_STRETCH_SECONDS)
      stretches.push([begin, end]);
  };
  let begin = null;
  let previous = 0;
  let time = 0;
  for (const line of run.stdout.split("\n")) {
    const at = line.match(/pts_time:([\d.]+)/);
    if (at) {
      time = Number(at[1]);
      continue;
    }
    const moved = line.match(/YMAX=([\d.]+)/);
    if (!moved) continue;
    if (Number(moved[1]) < CHANGED_PIXEL) {
      if (begin === null) begin = previous;
    } else {
      close(begin, previous);
      begin = null;
    }
    previous = time;
  }
  close(begin, previous);
  return stretches;
}

/**
 * The ffmpeg filter that keeps KEEP_STILL_SECONDS of every still stretch in
 * the video and drops the rest, and how many seconds it drops.
 */
export function stillCutFilter(video) {
  const cuts = stillStretches(video)
    .map(([a, b]) => [a + KEEP_STILL_SECONDS, b - 0.2])
    .filter(([a, b]) => b - a > 0.5);
  let filter = `fps=${FPS}`;
  if (cuts.length > 0) {
    const keep = cuts
      .map(([a, b]) => `between(t,${a.toFixed(2)},${b.toFixed(2)})`)
      .join("+");
    filter += `,select='not(${keep})',setpts=N/${FPS}/TB`;
  }
  return {
    filter,
    secondsCut: cuts.reduce((sum, [a, b]) => sum + (b - a), 0),
  };
}

/** H.264 that GitHub, Slack and the guide play inline. */
export const H264 = [
  "-c:v",
  "libx264",
  "-preset",
  "slow",
  "-crf",
  "22",
  "-pix_fmt",
  "yuv420p",
  "-movflags",
  "+faststart",
  "-an",
];
