import type { QueryStreamEvent } from "@/lib/types";

export interface SseFrame {
  id?: string;
  event?: string;
  data: string;
}

export interface SseParser {
  push(chunk: string): void;
  finish(): void;
}

export function createSseParser(onFrame: (frame: SseFrame) => void): SseParser {
  let buffer = "";

  const drain = (flush: boolean) => {
    buffer = buffer.replaceAll("\r\n", "\n").replaceAll("\r", "\n");
    let boundary = buffer.indexOf("\n\n");
    while (boundary >= 0) {
      emitFrame(buffer.slice(0, boundary), onFrame);
      buffer = buffer.slice(boundary + 2);
      boundary = buffer.indexOf("\n\n");
    }
    if (flush && buffer.length > 0) {
      emitFrame(buffer, onFrame);
      buffer = "";
    }
  };

  return {
    push(chunk) {
      buffer += chunk;
      drain(false);
    },
    finish() {
      drain(true);
    },
  };
}

export function parseQueryEvent(frame: SseFrame): QueryStreamEvent | null {
  if (frame.event !== "query" || frame.data.length === 0) {
    return null;
  }
  const value: unknown = JSON.parse(frame.data);
  if (!isQueryStreamEvent(value)) {
    throw new Error("Invalid query stream event");
  }
  return value;
}

function emitFrame(block: string, onFrame: (frame: SseFrame) => void) {
  if (block.length === 0) {
    return;
  }
  let id: string | undefined;
  let event: string | undefined;
  const data: string[] = [];
  for (const line of block.split("\n")) {
    if (line.startsWith(":")) {
      continue;
    }
    const separator = line.indexOf(":");
    const field = separator < 0 ? line : line.slice(0, separator);
    let value = separator < 0 ? "" : line.slice(separator + 1);
    if (value.startsWith(" ")) {
      value = value.slice(1);
    }
    if (field === "id" && !value.includes("\0")) {
      id = value;
    } else if (field === "event") {
      event = value;
    } else if (field === "data") {
      data.push(value);
    }
  }
  if (data.length > 0) {
    onFrame({ id, event, data: data.join("\n") });
  }
}

function isQueryStreamEvent(value: unknown): value is QueryStreamEvent {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    candidate.contract_version === "1.0" &&
    typeof candidate.query_id === "string" &&
    typeof candidate.sequence === "number" &&
    (candidate.event_type === "STATE_CHANGED" || candidate.event_type === "TERMINAL") &&
    typeof candidate.snapshot === "object" &&
    candidate.snapshot !== null
  );
}
