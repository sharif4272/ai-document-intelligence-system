"use client";

import { api, API_URL } from "@/lib/api";
import { usePolling } from "@/lib/usePolling";
import { cn } from "@/lib/format";

/**
 * Small indicator in the sidebar: is the Spring Boot backend reachable?
 * Pings a cheap endpoint every 10 seconds, so problems are visible immediately.
 */
export function BackendStatus() {
  const { data, error } = usePolling(() => api.stats().then(() => true), () => false, { idleMs: 10000 });
  const online = data === true && !error;
  return (
    <div className="flex items-center gap-2.5 text-sm" title={API_URL}>
      <span className={cn("h-2 w-2 rounded-full", online ? "bg-emerald-400" : error ? "bg-red-400" : "bg-slate-500")} />
      <span className={online ? "text-slate-200" : error ? "text-red-300" : "text-slate-400"}>
        {online ? "Server connected" : error ? "Server not reachable" : "Connecting…"}
      </span>
    </div>
  );
}
