/** "3:07" ou "1:02:03". */
export function formatDuration(seconds: number): string {
  const total = Math.max(0, Math.floor(seconds || 0));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const ss = String(s).padStart(2, "0");
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`;
}

/** "12 músicas", "1 música". */
export function plural(n: number, one: string, many: string): string {
  return `${n} ${n === 1 ? one : many}`;
}

export function formatLabel(mime: string): string {
  const sub = (mime.split("/")[1] ?? mime).toLowerCase();
  switch (sub) {
    case "flac":
    case "x-flac":
      return "FLAC";
    case "mpeg":
    case "mp3":
      return "MP3";
    case "mp4":
    case "m4a":
    case "x-m4a":
    case "aac":
      return "AAC";
    case "ogg":
    case "vorbis":
      return "OGG";
    case "opus":
      return "Opus";
    case "wav":
    case "x-wav":
    case "wave":
      return "WAV";
    case "aiff":
    case "x-aiff":
      return "AIFF";
    default:
      return sub.toUpperCase();
  }
}

/** "FLAC · 941 kbps"; `null` sem informação. */
export function audioInfo(track: { mime?: string; bitrate?: number | null } | undefined): string | null {
  if (!track) return null;
  const parts = [track.mime ? formatLabel(track.mime) : null, track.bitrate ? `${track.bitrate} kbps` : null];
  const text = parts.filter(Boolean).join(" · ");
  return text || null;
}
