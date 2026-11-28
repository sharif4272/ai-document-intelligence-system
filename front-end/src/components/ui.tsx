/**
 * Small, dependency-free UI building blocks (Tailwind CSS).
 * Every page is built from these, so the look of the whole app is decided here.
 */
import Link from "next/link";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { cn } from "@/lib/format";
import { Icon, type IconName } from "@/components/Icon";

// ------------------------------------------------------------------ Card

export function Card({ title, subtitle, icon, actions, children, className, padded = true }: {
  title?: ReactNode;
  subtitle?: ReactNode;
  icon?: IconName;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
  /** false = no inner padding (for full-width tables) */
  padded?: boolean;
}) {
  return (
    <section className={cn("rounded-xl border border-stone-200 bg-white shadow-card", className)}>
      {(title || actions) && (
        <header className="flex flex-wrap items-center justify-between gap-3 border-b border-stone-100 px-5 py-4">
          <div className="flex items-center gap-3">
            {icon && (
              <span className="grid h-8 w-8 place-items-center rounded-lg bg-brand-50 text-brand-600">
                <Icon name={icon} className="h-4.5 w-4.5" />
              </span>
            )}
            <div>
              <h2 className="text-sm font-semibold text-slate-900">{title}</h2>
              {subtitle && <p className="text-xs text-slate-500">{subtitle}</p>}
            </div>
          </div>
          <div className="flex items-center gap-2">{actions}</div>
        </header>
      )}
      <div className={padded ? "p-5" : "p-2"}>{children}</div>
    </section>
  );
}

// ------------------------------------------------------------------ Button

type Variant = "primary" | "secondary" | "danger" | "ghost";
type Size = "sm" | "md";

export function Button({ variant = "primary", size = "md", icon, className, children, ...props }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; size?: Size; icon?: IconName }) {
  const styles: Record<Variant, string> = {
    primary: "bg-brand-600 text-white shadow-xs hover:bg-brand-700 disabled:bg-stone-300 disabled:shadow-none",
    secondary: "bg-white text-slate-700 shadow-xs ring-1 ring-stone-300 hover:bg-sand-50 disabled:text-slate-400",
    danger: "bg-white text-red-600 shadow-xs ring-1 ring-red-200 hover:bg-red-50 disabled:text-red-300",
    ghost: "text-slate-600 hover:bg-stone-100 hover:text-slate-900 disabled:text-slate-300",
  };
  const sizes: Record<Size, string> = {
    sm: "gap-1 rounded-md px-2.5 py-1.5 text-xs",
    md: "gap-1.5 rounded-lg px-4 py-2 text-sm",
  };
  return (
    <button
      className={cn(
        "inline-flex items-center justify-center font-medium whitespace-nowrap transition-colors disabled:cursor-not-allowed",
        sizes[size],
        styles[variant],
        className,
      )}
      {...props}
    >
      {icon && <Icon name={icon} className={size === "sm" ? "h-3.5 w-3.5" : "h-4 w-4"} strokeWidth={1.9} />}
      {children}
    </button>
  );
}

// ------------------------------------------------------------------ Badge

export type Tone = "gray" | "blue" | "green" | "amber" | "red" | "indigo";

const TONES: Record<Tone, { badge: string; dot: string }> = {
  gray: { badge: "bg-stone-100 text-stone-700 ring-stone-200", dot: "bg-stone-400" },
  blue: { badge: "bg-sky-50 text-sky-700 ring-sky-200", dot: "bg-sky-500" },
  green: { badge: "bg-emerald-50 text-emerald-700 ring-emerald-200", dot: "bg-emerald-500" },
  amber: { badge: "bg-amber-50 text-amber-800 ring-amber-200", dot: "bg-amber-500" },
  red: { badge: "bg-red-50 text-red-700 ring-red-200", dot: "bg-red-500" },
  indigo: { badge: "bg-brand-50 text-brand-700 ring-brand-200", dot: "bg-brand-500" },
};

export function Badge({ tone = "gray", dot = false, children }: {
  tone?: Tone;
  /** small coloured dot before the text */
  dot?: boolean;
  children: ReactNode;
}) {
  return (
    <span className={cn("inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium whitespace-nowrap ring-1 ring-inset", TONES[tone].badge)}>
      {dot && <span className={cn("h-1.5 w-1.5 rounded-full", TONES[tone].dot)} />}
      {children}
    </span>
  );
}

// ------------------------------------------------------------------ Progress

export function ProgressBar({ value, tone = "indigo", active = false }: {
  value: number;
  tone?: "indigo" | "red" | "green";
  /** animated stripes while the job is running */
  active?: boolean;
}) {
  const color = { indigo: "bg-brand-500", red: "bg-red-500", green: "bg-emerald-500" }[tone];
  return (
    <div className="h-2 w-full overflow-hidden rounded-full bg-stone-100">
      <div
        className={cn("h-full rounded-full transition-all duration-700 ease-out", color, active && "stripes animate-shimmer")}
        style={{ width: `${Math.min(100, Math.max(3, value))}%` }}
      />
    </div>
  );
}

// ------------------------------------------------------------------ Messages

export function ErrorBox({ message }: { message: string }) {
  return (
    <div className="flex items-start gap-3 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
      <Icon name="error" className="mt-0.5 h-5 w-5 shrink-0 text-red-500" />
      <span className="break-words">{message}</span>
    </div>
  );
}

export function Notice({ ok, children }: { ok: boolean; children: ReactNode }) {
  return (
    <div className={cn("flex items-start gap-3 rounded-lg border px-4 py-3 text-sm",
      ok ? "border-emerald-200 bg-emerald-50 text-emerald-800" : "border-red-200 bg-red-50 text-red-700")}>
      <Icon name={ok ? "check" : "error"} className={cn("mt-0.5 h-5 w-5 shrink-0", ok ? "text-emerald-500" : "text-red-500")} />
      <span>{children}</span>
    </div>
  );
}

export function Empty({ children, icon = "inbox" }: { children: ReactNode; icon?: IconName }) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-12 text-center text-sm text-slate-500">
      <span className="grid h-12 w-12 place-items-center rounded-xl bg-sand-100 text-stone-400">
        <Icon name={icon} className="h-6 w-6" />
      </span>
      <div>{children}</div>
    </div>
  );
}

export function Spinner({ className = "h-4 w-4" }: { className?: string }) {
  return <span className={cn("inline-block animate-spin rounded-full border-2 border-stone-200 border-t-brand-600", className)} />;
}

export function Loading({ label = "Loading…" }: { label?: string }) {
  return (
    <div className="flex items-center justify-center gap-2 py-12 text-sm text-slate-500">
      <Spinner /> {label}
    </div>
  );
}

// ------------------------------------------------------------------ Page header

export function PageHeader({ title, subtitle, back, actions }: {
  title: ReactNode;
  subtitle?: ReactNode;
  back?: { href: string; label: string };
  actions?: ReactNode;
}) {
  return (
    <div className="mb-7 flex flex-wrap items-end justify-between gap-4">
      <div className="min-w-0">
        {back && (
          <Link href={back.href} className="group mb-3 inline-flex items-center gap-1.5 text-sm font-medium text-slate-500 hover:text-brand-600">
            <Icon name="arrowLeft" className="h-4 w-4 transition group-hover:-translate-x-0.5" strokeWidth={2} />
            {back.label}
          </Link>
        )}
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">{title}</h1>
        {subtitle && <div className="mt-1.5 text-sm text-slate-500">{subtitle}</div>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

// ------------------------------------------------------------------ Segmented control (tabs / filters)

export function Segmented<T extends string>({ options, value, onChange, className }: {
  options: { value: T; label: ReactNode; count?: number }[];
  value: T;
  onChange: (value: T) => void;
  className?: string;
}) {
  return (
    <div className={cn("inline-flex flex-wrap gap-1 rounded-lg bg-sand-100 p-1 ring-1 ring-stone-200", className)}>
      {options.map((o) => {
        const active = o.value === value;
        return (
          <button
            key={o.value}
            type="button"
            onClick={() => onChange(o.value)}
            className={cn(
              "inline-flex items-center gap-2 rounded-md px-3.5 py-1.5 text-sm font-medium transition-colors",
              active ? "bg-white text-slate-900 shadow-xs ring-1 ring-stone-200" : "text-slate-600 hover:text-slate-900",
            )}
          >
            {o.label}
            {o.count !== undefined && (
              <span className={cn("rounded-full px-1.5 text-[11px] tabular-nums", active ? "bg-brand-50 text-brand-700" : "bg-stone-200 text-stone-600")}>
                {o.count}
              </span>
            )}
          </button>
        );
      })}
    </div>
  );
}

// ------------------------------------------------------------------ Stat card

/** Soft tinted icon tiles – each number has its own colour so the eye finds it quickly. */
const STAT_TONES = {
  teal: { tile: "bg-brand-50 text-brand-600", bar: "bg-brand-500" },
  blue: { tile: "bg-sky-50 text-sky-600", bar: "bg-sky-500" },
  amber: { tile: "bg-amber-50 text-amber-600", bar: "bg-amber-500" },
  red: { tile: "bg-rose-50 text-rose-600", bar: "bg-rose-500" },
  stone: { tile: "bg-stone-100 text-stone-500", bar: "bg-stone-400" },
};

export function StatCard({ label, value, hint, icon, tone = "teal", href }: {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  icon: IconName;
  tone?: keyof typeof STAT_TONES;
  href?: string;
}) {
  const t = STAT_TONES[tone];
  const body = (
    <div className="group relative h-full overflow-hidden rounded-xl border border-stone-200 bg-white p-5 shadow-card transition hover:-translate-y-0.5 hover:shadow-lift">
      <span className={cn("absolute inset-x-0 top-0 h-0.5", t.bar)} />
      <div className="flex items-start justify-between gap-3">
        <div>
          <div className="text-sm text-slate-500">{label}</div>
          <div className="mt-1.5 text-3xl font-bold tracking-tight text-slate-900 tabular-nums">{value}</div>
        </div>
        <span className={cn("grid h-10 w-10 shrink-0 place-items-center rounded-lg", t.tile)}>
          <Icon name={icon} className="h-5 w-5" strokeWidth={1.8} />
        </span>
      </div>
      {hint && <div className="mt-3 text-xs text-slate-500">{hint}</div>}
    </div>
  );
  return href ? <Link href={href} className="block h-full">{body}</Link> : body;
}

// ------------------------------------------------------------------ Pagination

export function Pagination({ page, pages, onChange }: { page: number; pages: number; onChange: (page: number) => void }) {
  if (pages <= 1) return null;
  return (
    <div className="flex items-center justify-between gap-2 border-t border-stone-100 px-3 pt-3 pb-1 text-sm">
      <span className="text-slate-500">Page <b className="font-semibold text-slate-700">{page + 1}</b> of {pages}</span>
      <div className="flex gap-2">
        <Button variant="secondary" size="sm" icon="chevronLeft" disabled={page === 0} onClick={() => onChange(page - 1)}>Previous</Button>
        <Button variant="secondary" size="sm" disabled={page + 1 >= pages} onClick={() => onChange(page + 1)}>
          Next <Icon name="chevronRight" className="h-3.5 w-3.5" strokeWidth={2} />
        </Button>
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ File type chip

const FILE_STYLE: Record<string, { cls: string; icon: IconName }> = {
  PDF: { cls: "bg-rose-50 text-rose-600 ring-rose-100", icon: "documents" },
  PNG: { cls: "bg-sky-50 text-sky-600 ring-sky-100", icon: "photo" },
  JPG: { cls: "bg-sky-50 text-sky-600 ring-sky-100", icon: "photo" },
  JPEG: { cls: "bg-sky-50 text-sky-600 ring-sky-100", icon: "photo" },
  TIFF: { cls: "bg-indigo-50 text-indigo-500 ring-indigo-100", icon: "photo" },
  TIF: { cls: "bg-indigo-50 text-indigo-500 ring-indigo-100", icon: "photo" },
  XLSX: { cls: "bg-emerald-50 text-emerald-600 ring-emerald-100", icon: "table" },
  XLS: { cls: "bg-emerald-50 text-emerald-600 ring-emerald-100", icon: "table" },
  CSV: { cls: "bg-lime-50 text-lime-700 ring-lime-100", icon: "table" },
};

/** Coloured square icon that tells the file type at a glance. */
export function FileIcon({ type, className = "h-10 w-10" }: { type: string; className?: string }) {
  const s = FILE_STYLE[type.toUpperCase()] ?? { cls: "bg-stone-50 text-stone-500 ring-stone-100", icon: "documents" as IconName };
  return (
    <span className={cn("grid shrink-0 place-items-center rounded-lg ring-1 ring-inset", s.cls, className)}>
      <Icon name={s.icon} className="h-5 w-5" />
    </span>
  );
}
