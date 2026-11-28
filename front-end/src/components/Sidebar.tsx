"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/format";
import { Icon, type IconName } from "@/components/Icon";
import { BackendStatus } from "@/components/BackendStatus";

const LINKS: { href: string; label: string; icon: IconName }[] = [
  { href: "/", label: "Overview", icon: "dashboard" },
  { href: "/documents", label: "Documents", icon: "documents" },
  { href: "/invoices", label: "Invoices", icon: "invoice" },
  { href: "/search", label: "Search", icon: "search" },
];

/** Dark navigation bar on the left. usePathname() tells which link is the current page. */
export function Sidebar() {
  const pathname = usePathname();
  const isActive = (href: string) => (href === "/" ? pathname === "/" : pathname.startsWith(href));

  return (
    <aside className="flex w-60 shrink-0 flex-col bg-ink-900 text-slate-300">
      <Link href="/" className="flex items-center gap-3 px-5 pt-6 pb-8">
        {/* monogram logo with a small amber dot */}
        <span className="relative grid h-9 w-9 place-items-center rounded-lg bg-brand-500 text-sm font-bold text-white">
          DI
          <span className="absolute -top-0.5 -right-0.5 h-2.5 w-2.5 rounded-full bg-accent-400 ring-2 ring-ink-900" />
        </span>
        <span>
          <span className="block text-[15px] font-semibold text-white">DocIntel</span>
          <span className="block text-xs text-slate-400">Invoice processing</span>
        </span>
      </Link>

      <div className="px-5 pb-2 text-[11px] font-semibold tracking-wide text-slate-500 uppercase">Menu</div>
      <nav className="flex flex-col gap-1 px-3">
        {LINKS.map((link) => {
          const active = isActive(link.href);
          return (
            <Link
              key={link.href}
              href={link.href}
              className={cn(
                "relative flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium transition-colors",
                active ? "bg-ink-700 text-white" : "text-slate-400 hover:bg-ink-800 hover:text-white",
              )}
            >
              {active && <span className="absolute top-2.5 bottom-2.5 -left-3 w-1 rounded-r bg-accent-400" />}
              <Icon name={link.icon} className={cn("h-5 w-5", active ? "text-brand-300" : "text-slate-500")} />
              {link.label}
            </Link>
          );
        })}
      </nav>

      <div className="mx-3 mt-auto mb-4 rounded-lg bg-ink-800 px-4 py-3 ring-1 ring-ink-700">
        <BackendStatus />
      </div>
    </aside>
  );
}
