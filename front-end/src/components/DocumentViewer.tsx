"use client";

import { useEffect, useRef, useState, type PointerEvent, type ReactNode } from "react";
import { api } from "@/lib/api";
import { FileIcon, Spinner } from "@/components/ui";
import { Icon, type IconName } from "@/components/Icon";
import { cn } from "@/lib/format";

const ZOOM_STEPS = [0.5, 0.75, 1, 1.25, 1.5, 2, 2.5, 3];

/**
 * Viewer for the original uploaded file, with a small toolbar.
 *
 * - Images (PNG/JPG): zoom, fit to width, rotate, drag to pan, Ctrl + mouse wheel to zoom.
 * - PDF: shown by the browser's own PDF viewer (it has its own page controls).
 * - TIFF / spreadsheets: browsers cannot display them, so a download is offered instead.
 * - "Clean copy" tab (optional): the extracted values drawn as a modern invoice.
 * - "Text" tab: the text the system read from the file, with line numbers and a copy button.
 */
export function DocumentViewer({ documentId, fileName, fileType, text, cleanView, height = "h-[70vh]" }: {
  documentId: string;
  fileName: string;
  fileType: string;
  /** extracted text; when given, a "Text" tab is shown */
  text?: string | null;
  /** optional clean rendering of the extracted data; when given, a "Clean copy" tab is shown */
  cleanView?: ReactNode;
  height?: string;
}) {
  const url = api.fileUrl(documentId);
  const type = fileType.toUpperCase();
  const isImage = ["PNG", "JPG", "JPEG"].includes(type);
  const isPdf = type === "PDF";
  const previewable = isImage || isPdf;

  const [view, setView] = useState<"file" | "clean" | "text">(previewable ? "file" : cleanView ? "clean" : text != null ? "text" : "file");
  const [zoom, setZoom] = useState(1);
  const [rotation, setRotation] = useState(0);

  const zoomIn = () => setZoom((z) => ZOOM_STEPS.find((s) => s > z + 0.001) ?? z);
  const zoomOut = () => setZoom((z) => [...ZOOM_STEPS].reverse().find((s) => s < z - 0.001) ?? z);

  return (
    <div className="overflow-hidden rounded-xl border border-stone-200 bg-white shadow-card">
      {/* ---------------- toolbar ---------------- */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-stone-200 px-3 py-2">
        <div className="flex min-w-0 items-center gap-2.5">
          <FileIcon type={type} className="h-8 w-8" />
          <div className="min-w-0">
            <div className="truncate text-sm font-semibold text-slate-800" title={fileName}>{fileName}</div>
            <div className="text-[11px] text-slate-500">{type} · original file</div>
          </div>
        </div>

        <div className="flex items-center gap-1.5">
          {(text != null || cleanView) && (
            <div className="mr-1 flex rounded-lg bg-sand-100 p-0.5 ring-1 ring-stone-200">
              {previewable && <ViewTab active={view === "file"} onClick={() => setView("file")} icon="eye">File</ViewTab>}
              {cleanView && <ViewTab active={view === "clean"} onClick={() => setView("clean")} icon="invoice">Clean copy</ViewTab>}
              {text != null && <ViewTab active={view === "text"} onClick={() => setView("text")} icon="text">Text</ViewTab>}
            </div>
          )}

          {view === "file" && isImage && (
            <div className="flex items-center rounded-lg ring-1 ring-stone-200">
              <ToolButton icon="minus" label="Zoom out" onClick={zoomOut} disabled={zoom <= ZOOM_STEPS[0]} />
              <button className="w-12 text-center text-xs font-semibold text-slate-600 tabular-nums hover:text-slate-900" title="Reset to fit width"
                      onClick={() => { setZoom(1); setRotation(0); }}>
                {Math.round(zoom * 100)}%
              </button>
              <ToolButton icon="plus" label="Zoom in" onClick={zoomIn} disabled={zoom >= ZOOM_STEPS[ZOOM_STEPS.length - 1]} />
              <span className="h-5 w-px bg-stone-200" />
              <ToolButton icon="rotate" label="Rotate" onClick={() => setRotation((r) => (r + 90) % 360)} />
            </div>
          )}

          <a href={url} target="_blank" rel="noreferrer" title="Open in a new tab"
             className="grid h-8 w-8 place-items-center rounded-lg text-slate-500 ring-1 ring-stone-200 transition-colors hover:bg-sand-50 hover:text-slate-900">
            <Icon name="external" className="h-4 w-4" strokeWidth={1.8} />
          </a>
          <a href={url} download={fileName} title="Download"
             className="grid h-8 w-8 place-items-center rounded-lg text-slate-500 ring-1 ring-stone-200 transition-colors hover:bg-sand-50 hover:text-slate-900">
            <Icon name="download" className="h-4 w-4" strokeWidth={1.8} />
          </a>
        </div>
      </div>

      {/* ---------------- content ---------------- */}
      {view === "clean" && cleanView ? (
        <div className={cn("dot-grid-light overflow-auto bg-sand-100 p-6", height)}>{cleanView}</div>
      ) : view === "text" ? (
        <TextView text={text ?? ""} height={height} />
      ) : isImage ? (
        <ImageView url={url} alt={fileName} zoom={zoom} rotation={rotation} height={height}
                   onZoom={(dir) => (dir > 0 ? zoomIn() : zoomOut())} />
      ) : isPdf ? (
        <iframe src={url} title={fileName} className={cn("block w-full bg-sand-100", height)} />
      ) : (
        <div className={cn("flex flex-col items-center justify-center gap-3 bg-sand-50 p-8 text-center", height)}>
          <FileIcon type={type} className="h-14 w-14" />
          <p className="max-w-xs text-sm text-slate-600">
            Browsers cannot show <b>{type}</b> files directly. Download the file, or switch to the <b>Text</b> tab to see what was read from it.
          </p>
          <a href={url} download={fileName} className="inline-flex items-center gap-1.5 rounded-lg bg-brand-600 px-4 py-2 text-sm font-medium text-white hover:bg-brand-700">
            <Icon name="download" className="h-4 w-4" /> Download file
          </a>
        </div>
      )}
    </div>
  );
}

// ------------------------------------------------------------------ image

function ImageView({ url, alt, zoom, rotation, height, onZoom }: {
  url: string;
  alt: string;
  zoom: number;
  rotation: number;
  height: string;
  onZoom: (direction: 1 | -1) => void;
}) {
  const box = useRef<HTMLDivElement>(null);
  const drag = useRef<{ x: number; y: number; left: number; top: number } | null>(null);
  const [state, setState] = useState<"loading" | "ready" | "error">("loading");
  const [dragging, setDragging] = useState(false);

  // Ctrl + mouse wheel zooms. Needs a non-passive listener so the page itself does not zoom.
  const zoomRef = useRef(onZoom);
  useEffect(() => { zoomRef.current = onZoom; });
  useEffect(() => {
    const el = box.current;
    if (!el) return;
    const onWheel = (e: WheelEvent) => {
      if (!e.ctrlKey) return;
      e.preventDefault();
      zoomRef.current(e.deltaY < 0 ? 1 : -1);
    };
    el.addEventListener("wheel", onWheel, { passive: false });
    return () => el.removeEventListener("wheel", onWheel);
  }, []);

  // Drag to pan when the image is larger than the box.
  function down(e: PointerEvent) {
    const el = box.current;
    if (!el || zoom <= 1) return;
    drag.current = { x: e.clientX, y: e.clientY, left: el.scrollLeft, top: el.scrollTop };
    setDragging(true);
    el.setPointerCapture(e.pointerId);
  }
  function move(e: PointerEvent) {
    const el = box.current;
    if (!el || !drag.current) return;
    el.scrollLeft = drag.current.left - (e.clientX - drag.current.x);
    el.scrollTop = drag.current.top - (e.clientY - drag.current.y);
  }
  function up() {
    drag.current = null;
    setDragging(false);
  }

  const sideways = rotation % 180 !== 0;

  return (
    <div
      ref={box}
      onPointerDown={down}
      onPointerMove={move}
      onPointerUp={up}
      onPointerCancel={up}
      className={cn(
        "dot-grid-light relative overflow-auto bg-sand-100",
        height,
        zoom > 1 && (dragging ? "cursor-grabbing select-none" : "cursor-grab"),
      )}
    >
      {state === "loading" && (
        <div className="absolute inset-0 grid place-items-center text-sm text-slate-500">
          <span className="flex items-center gap-2"><Spinner /> Loading file…</span>
        </div>
      )}
      {state === "error" && (
        <div className="absolute inset-0 grid place-items-center p-6 text-center text-sm text-red-600">
          The file could not be loaded. Try “Open in a new tab”.
        </div>
      )}
      <div className="flex min-h-full min-w-full items-start justify-center p-6" style={{ width: `${Math.max(100, zoom * 100)}%` }}>
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={url}
          alt={alt}
          draggable={false}
          onLoad={() => setState("ready")}
          onError={() => setState("error")}
          className={cn("h-auto rounded-sm bg-white shadow-lift ring-1 ring-black/5 transition-[width,transform] duration-200", state !== "ready" && "opacity-0")}
          style={{
            width: `${(sideways ? 70 : 92) * Math.min(zoom, 1)}%`,
            transform: `rotate(${rotation}deg)`,
            marginTop: sideways ? "12%" : undefined,
          }}
        />
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ text

function TextView({ text, height }: { text: string; height: string }) {
  const [copied, setCopied] = useState(false);
  const lines = (text || "(no text)").split("\n");

  async function copy() {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      /* clipboard not allowed – ignore */
    }
  }

  return (
    <div className={cn("relative overflow-auto bg-sand-50", height)}>
      <button onClick={copy}
              className="sticky top-3 z-10 float-right mr-3 inline-flex items-center gap-1 rounded-md bg-white px-2.5 py-1 text-xs font-medium text-slate-600 shadow-xs ring-1 ring-stone-200 hover:text-slate-900">
        <Icon name={copied ? "check" : "copy"} className="h-3.5 w-3.5" strokeWidth={2} />
        {copied ? "Copied" : "Copy"}
      </button>
      <table className="w-full border-collapse font-mono text-xs leading-6">
        <tbody>
          {lines.map((line, i) => (
            <tr key={i} className="hover:bg-amber-50/60">
              <td className="w-10 border-r border-stone-200 bg-sand-100 pr-2 text-right align-top text-[10px] text-stone-400 select-none tabular-nums">{i + 1}</td>
              <td className="px-4 whitespace-pre-wrap text-slate-700">{line || " "}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

// ------------------------------------------------------------------ small buttons

function ToolButton({ icon, label, onClick, disabled }: { icon: IconName; label: string; onClick: () => void; disabled?: boolean }) {
  return (
    <button onClick={onClick} disabled={disabled} title={label}
            className="grid h-8 w-8 place-items-center text-slate-500 transition-colors hover:text-slate-900 disabled:text-slate-300">
      <Icon name={icon} className="h-4 w-4" strokeWidth={2} />
    </button>
  );
}

function ViewTab({ active, onClick, icon, children }: { active: boolean; onClick: () => void; icon: IconName; children: ReactNode }) {
  return (
    <button onClick={onClick}
            className={cn("inline-flex items-center gap-1 rounded-md px-2.5 py-1 text-xs font-medium transition-colors",
              active ? "bg-white text-slate-900 shadow-xs ring-1 ring-stone-200" : "text-slate-500 hover:text-slate-800")}>
      <Icon name={icon} className="h-3.5 w-3.5" strokeWidth={1.9} />
      {children}
    </button>
  );
}
