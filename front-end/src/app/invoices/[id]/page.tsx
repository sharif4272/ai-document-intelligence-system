"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useMemo, useState, type ReactNode } from "react";
import { api, type InvoiceDetail, type Issue, type LineItem } from "@/lib/api";
import { usePolling } from "@/lib/usePolling";
import { Button, Card, Empty, ErrorBox, Loading, Notice } from "@/components/ui";
import { Icon, type IconName } from "@/components/Icon";
import { Confidence, InvoiceStatusBadge } from "@/components/StatusBadge";
import { typeFromName } from "@/components/FilePreview";
import { DocumentViewer } from "@/components/DocumentViewer";
import { InvoicePaper } from "@/components/InvoicePaper";
import { cn, date, dateTime, fieldLabel, money } from "@/lib/format";

/** Header fields; keys match the backend's canonical field names. */
const FIELDS = [
  { key: "invoice_number", prop: "invoiceNumber", type: "text" },
  { key: "invoice_date", prop: "invoiceDate", type: "date" },
  { key: "supplier_name", prop: "supplierName", type: "text" },
  { key: "customer_name", prop: "customerName", type: "text" },
  { key: "currency", prop: "currency", type: "text" },
  { key: "subtotal", prop: "subtotal", type: "number" },
  { key: "tax", prop: "tax", type: "number" },
  { key: "total", prop: "total", type: "number" },
] as const;

type FieldKey = (typeof FIELDS)[number]["key"];
type FormValues = Record<FieldKey, string>;

/** The form is split into three small groups so the eye finds a value quickly. */
const GROUPS: { title: string; icon: IconName; keys: FieldKey[] }[] = [
  { title: "Invoice", icon: "invoice", keys: ["invoice_number", "invoice_date", "currency"] },
  { title: "Parties", icon: "user", keys: ["supplier_name", "customer_name"] },
  { title: "Amounts", icon: "table", keys: ["subtotal", "tax", "total"] },
];

const REQUIRED: FieldKey[] = ["invoice_number", "invoice_date", "supplier_name", "total"];

function toForm(inv: InvoiceDetail): FormValues {
  const values = {} as FormValues;
  FIELDS.forEach((f) => {
    const v = inv[f.prop];
    values[f.key] = v === null || v === undefined ? "" : String(v);
  });
  return values;
}

/** "" → null, "12.5" → 12.5 */
const num = (v: string | number | null | undefined): number | null =>
  v === "" || v === null || v === undefined || Number.isNaN(Number(v)) ? null : Number(v);

/** Same tolerance idea as the backend: 2 cents, or 0.1 % for large amounts. */
const close = (a: number, b: number) => Math.abs(a - b) <= Math.max(0.02, Math.abs(b) * 0.001);

/**
 * Review screen: original document on the left, extracted values on the right.
 * Every value shows its confidence and the text it was read from; values can be corrected
 * (logged + re-validated on the server) and the invoice approved.
 */
export default function InvoicePage() {
  const { id } = useParams<{ id: string }>();
  const { data: invoice, error, setData } = usePolling<InvoiceDetail>(() => api.getInvoice(id), () => false, { deps: [id] });
  const [flash, setFlash] = useState<string | null>(null);

  if (error) return <ErrorBox message={error} />;
  if (!invoice) return <Loading />;
  // The key re-creates the editor (and its form state) whenever the server returns a new version.
  const version = `${invoice.updatedAt}-${invoice.status}-${invoice.corrections.length}`;
  return (
    <InvoiceEditor
      key={version}
      invoice={invoice}
      flash={flash}
      onSaved={(updated, text) => { setFlash(text); setData(updated); }}
    />
  );
}

function InvoiceEditor({ invoice, flash, onSaved }: {
  invoice: InvoiceDetail;
  flash: string | null;
  onSaved: (inv: InvoiceDetail, message: string) => void;
}) {
  const id = invoice.id;
  const original = useMemo(() => toForm(invoice), [invoice]);
  const [form, setForm] = useState<FormValues>(original);
  const [items, setItems] = useState<LineItem[]>(() => invoice.lineItems.map((li) => ({ ...li })));
  const [itemsChanged, setItemsChanged] = useState(false);
  const [reviewer, setReviewer] = useState("reviewer");
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(flash ? { ok: true, text: flash } : null);

  const issuesByField = useMemo(() => {
    const map: Record<string, Issue[]> = {};
    invoice.issues.forEach((i) => {
      const key = i.field ?? "_general";
      (map[key] ??= []).push(i);
    });
    return map;
  }, [invoice]);

  const changedFields = FIELDS.filter((f) => form[f.key] !== original[f.key]).map((f) => f.key);
  const dirty = changedFields.length > 0 || itemsChanged;
  const changeCount = changedFields.length + (itemsChanged ? 1 : 0);
  const lineSum = items.reduce((sum, li) => sum + (Number(li.amount) || 0), 0);
  const currency = form.currency || invoice.currency || "";
  const errors = invoice.issues.filter((i) => i.severity === "ERROR").length;
  const warnings = invoice.issues.filter((i) => i.severity === "WARNING").length;

  async function save() {
    setSaving(true);
    setMessage(null);
    try {
      const fields: Record<string, string> = {};
      changedFields.forEach((k) => (fields[k] = form[k]));
      const updated = await api.correctInvoice(id, fields, itemsChanged ? items : null, reviewer);
      onSaved(updated, `Saved and checked again. Status: ${updated.status.replace("_", " ").toLowerCase()}.`);
    } catch (e) {
      setMessage({ ok: false, text: e instanceof Error ? e.message : String(e) });
    } finally {
      setSaving(false);
    }
  }

  async function approve() {
    setSaving(true);
    setMessage(null);
    try {
      onSaved(await api.approveInvoice(id, reviewer), "Invoice approved.");
    } catch (e) {
      setMessage({ ok: false, text: e instanceof Error ? e.message : String(e) });
    } finally {
      setSaving(false);
    }
  }

  function discard() {
    setForm(original);
    setItems(invoice.lineItems.map((li) => ({ ...li })));
    setItemsChanged(false);
  }

  function updateItem(index: number, key: keyof LineItem, value: string) {
    setItems((list) => list.map((li, i) => {
      if (i !== index) return li;
      if (key === "description") return { ...li, description: value || null };
      return { ...li, [key]: value === "" ? null : Number(value) };
    }));
    setItemsChanged(true);
  }

  const fileType = typeFromName(invoice.fileName);
  const pages = invoice.pageFrom ? `p.${invoice.pageFrom}${invoice.pageTo && invoice.pageTo !== invoice.pageFrom ? `–${invoice.pageTo}` : ""}` : null;

  return (
    <div className="pb-20">
      {/* ---------------- top bar: back link + actions ---------------- */}
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <Link href="/invoices" className="group inline-flex items-center gap-1.5 text-sm font-medium text-slate-500 hover:text-brand-600">
          <Icon name="arrowLeft" className="h-4 w-4 transition group-hover:-translate-x-0.5" strokeWidth={2} />
          Invoices
        </Link>
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Icon name="user" className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input className="input w-40 pl-9" value={reviewer} onChange={(e) => setReviewer(e.target.value)} title="Your name (saved with every change)" />
          </div>
          <Button icon="check" onClick={approve} disabled={dirty || saving || invoice.status === "APPROVED"}
                  title={dirty ? "Save or discard your changes first" : undefined}>
            {invoice.status === "APPROVED" ? "Approved" : "Approve invoice"}
          </Button>
        </div>
      </div>

      {message && <div className="mb-5"><Notice ok={message.ok}>{message.text}</Notice></div>}

      {/* ---------------- summary card ---------------- */}
      <section className="mb-6 overflow-hidden rounded-xl border border-stone-200 bg-white shadow-card">
        <div className="flex flex-wrap items-start justify-between gap-6 p-6">
          <div className="min-w-0">
            <div className="mb-2 flex flex-wrap items-center gap-2">
              <InvoiceStatusBadge status={invoice.status} />
              <span className="text-xs text-slate-500">{invoice.extractionSource === "LLM" ? "Read from document" : "Read from spreadsheet"}</span>
            </div>
            <h1 className="text-2xl font-bold tracking-tight text-slate-900">
              {form.invoice_number || <span className="text-slate-400">No invoice number</span>}
            </h1>
            <p className="mt-1 text-sm text-slate-600">
              <span className="font-semibold text-slate-800">{form.supplier_name || "Unknown supplier"}</span>
              {form.customer_name && <> <span className="text-slate-400">→</span> {form.customer_name}</>}
            </p>
            <Link href={`/documents/${invoice.documentId}`} className="mt-2 inline-flex items-center gap-1 text-xs font-medium text-brand-600 hover:text-brand-700">
              <Icon name="documents" className="h-3.5 w-3.5" />{invoice.fileName}{pages && ` · ${pages}`}
            </Link>
          </div>
          <div className="text-right">
            <div className="text-xs font-medium tracking-wide text-slate-500 uppercase">Total</div>
            <div className="mt-1 text-4xl font-bold tracking-tight text-slate-900 tabular-nums">
              {num(form.total) !== null ? money(num(form.total)) : "–"}
              <span className="ml-2 text-lg font-semibold text-slate-400">{currency}</span>
            </div>
            {num(form.tax) !== null && <div className="mt-1 text-xs text-slate-500">incl. tax {money(num(form.tax))}</div>}
          </div>
        </div>
        <dl className="grid grid-cols-2 divide-stone-100 border-t border-stone-100 bg-sand-50 sm:grid-cols-4 sm:divide-x">
          <Fact label="Invoice date" value={form.invoice_date ? date(form.invoice_date) : "–"} />
          <Fact label="Line items" value={items.length} />
          <Fact label="Findings" value={
            errors + warnings === 0 ? <span className="text-emerald-700">None</span> : (
              <span className="flex items-center gap-2">
                {errors > 0 && <span className="text-red-600">{errors} error{errors > 1 ? "s" : ""}</span>}
                {warnings > 0 && <span className="text-amber-700">{warnings} warning{warnings > 1 ? "s" : ""}</span>}
              </span>
            )
          } />
          <Fact label="Confidence" value={<Confidence value={invoice.overallConfidence} />} />
        </dl>
      </section>

      <div className="grid items-start gap-6 xl:grid-cols-2">
        {/* ---------------- left: source ---------------- */}
        <div className="xl:sticky xl:top-6">
          <DocumentViewer
            documentId={invoice.documentId}
            fileName={invoice.fileName ?? "document"}
            fileType={fileType}
            text={invoice.sourceText}
            cleanView={
              <InvoicePaper
                items={items}
                flagged={Object.keys(issuesByField).filter((k) => k !== "_general")}
                values={{
                  invoiceNumber: form.invoice_number,
                  invoiceDate: form.invoice_date,
                  supplierName: form.supplier_name,
                  customerName: form.customer_name,
                  currency,
                  subtotal: num(form.subtotal),
                  tax: num(form.tax),
                  total: num(form.total),
                }}
              />
            }
          />
        </div>

        {/* ---------------- right: checks, fields, lines ---------------- */}
        <div className="space-y-6">
          <LiveChecks form={form} items={items} lineSum={lineSum} />

          {issuesByField._general && <IssueList issues={issuesByField._general} />}

          <Card title="Extracted values" subtitle="Click a value to correct it. The text it was read from is shown below." icon="pencil">
            <div className="space-y-6">
              {GROUPS.map((g) => (
                <fieldset key={g.title}>
                  <legend className="mb-3 flex w-full items-center gap-2 text-xs font-semibold tracking-wide text-slate-500 uppercase">
                    <Icon name={g.icon} className="h-4 w-4 text-slate-400" />
                    {g.title}
                    <span className="h-px flex-1 bg-stone-200" />
                  </legend>
                  <div className="grid gap-x-5 gap-y-4 sm:grid-cols-2">
                    {g.keys.map((key) => {
                      const f = FIELDS.find((x) => x.key === key)!;
                      return (
                        <FieldInput
                          key={key}
                          label={fieldLabel(key)}
                          type={f.type}
                          value={form[key]}
                          required={REQUIRED.includes(key)}
                          changed={form[key] !== original[key]}
                          confidence={invoice.fieldConfidence?.[key]}
                          evidence={invoice.evidence?.[key]}
                          suggestion={invoice.suggestions?.[key]}
                          issues={issuesByField[key] ?? []}
                          onChange={(v) => setForm({ ...form, [key]: v })}
                        />
                      );
                    })}
                  </div>
                </fieldset>
              ))}
            </div>
          </Card>

          <Card
            title="Line items"
            subtitle={`${items.length} line(s)`}
            icon="table"
            padded={false}
            actions={
              <Button variant="secondary" size="sm" icon="plus"
                      onClick={() => { setItems([...items, { description: "", quantity: null, unitPrice: null, amount: null }]); setItemsChanged(true); }}>
                Add line
              </Button>
            }
          >
            {items.length === 0 ? <Empty icon="table">No line items.</Empty> : (
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead className="table-head">
                    <tr>
                      <th className="w-8">#</th>
                      <th>Description</th>
                      <th className="w-20">Qty</th>
                      <th className="w-28">Unit price</th>
                      <th className="w-28">Amount</th>
                      <th className="w-8" />
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-stone-100">
                    {items.map((li, i) => {
                      const q = num(li.quantity), p = num(li.unitPrice), a = num(li.amount);
                      const mathWrong = q !== null && p !== null && a !== null && !close(q * p, a);
                      return (
                        <tr key={i} className={cn(mathWrong && "bg-red-50/50")}>
                          <td className="px-4 py-2 text-xs text-slate-400 tabular-nums">{i + 1}</td>
                          <td className="py-2 pr-2"><input className="input py-1.5" value={li.description ?? ""} onChange={(e) => updateItem(i, "description", e.target.value)} /></td>
                          <td className="py-2 pr-2"><input className="input py-1.5 text-right" type="number" step="any" value={li.quantity ?? ""} onChange={(e) => updateItem(i, "quantity", e.target.value)} /></td>
                          <td className="py-2 pr-2"><input className="input py-1.5 text-right" type="number" step="0.01" value={li.unitPrice ?? ""} onChange={(e) => updateItem(i, "unitPrice", e.target.value)} /></td>
                          <td className="py-2 pr-2">
                            <input className={cn("input py-1.5 text-right", mathWrong && "border-red-300")} type="number" step="0.01" value={li.amount ?? ""}
                                   title={mathWrong ? `Qty × unit price = ${money(q! * p!)}` : undefined}
                                   onChange={(e) => updateItem(i, "amount", e.target.value)} />
                          </td>
                          <td className="py-2 pr-3 text-right">
                            <button className="rounded-md p-1.5 text-slate-400 transition-colors hover:bg-red-50 hover:text-red-600" title="Remove line"
                                    onClick={() => { setItems(items.filter((_, n) => n !== i)); setItemsChanged(true); }}>
                              <Icon name="x" className="h-4 w-4" strokeWidth={2} />
                            </button>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}

            {/* totals panel, like the bottom of a paper invoice */}
            <div className="flex justify-end border-t border-stone-100 px-5 py-4">
              <dl className="w-full max-w-xs space-y-1.5 text-sm">
                <TotalRow label="Sum of lines" value={money(lineSum)} muted />
                <TotalRow label="Subtotal" value={money(num(form.subtotal))} />
                <TotalRow label="Tax" value={money(num(form.tax))} />
                <div className="border-t border-stone-200 pt-1.5">
                  <TotalRow label="Total" value={`${money(num(form.total))} ${currency}`} strong />
                </div>
              </dl>
            </div>
            {issuesByField.line_items && <div className="px-5 pb-5"><IssueList issues={issuesByField.line_items} /></div>}
          </Card>

          <Card title="Findings from the server" subtitle={`${invoice.issues.length} finding(s) at the last check`} icon="shield">
            {invoice.issues.length === 0 ? <Empty icon="check">All checks passed.</Empty> : <IssueList issues={invoice.issues} />}
          </Card>

          <Card title="Change history" subtitle="Every manual change is logged with the reviewer's name" icon="clock">
            {invoice.corrections.length === 0 ? <Empty icon="pencil">No manual changes yet.</Empty> : (
              <ol className="space-y-3">
                {invoice.corrections.map((c, i) => (
                  <li key={i} className="flex gap-3 text-sm">
                    <span className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-accent-400" />
                    <div className="min-w-0">
                      <div className="text-slate-700">
                        <span className="font-semibold">{fieldLabel(c.field)}</span>{" "}
                        <span className="text-slate-400 line-through">{c.oldValue ?? "empty"}</span>
                        <span className="mx-1 text-slate-400">→</span>
                        <span className="font-medium text-slate-900">{c.newValue ?? "empty"}</span>
                      </div>
                      <div className="text-xs text-slate-500">{c.correctedBy} · {dateTime(c.createdAt)}</div>
                    </div>
                  </li>
                ))}
              </ol>
            )}
          </Card>
        </div>
      </div>

      {/* ---------------- unsaved-changes bar (only while editing) ---------------- */}
      {dirty && (
        <div className="sticky bottom-4 z-20 mt-6 flex justify-center">
          <div className="flex items-center gap-4 rounded-xl bg-ink-900 py-2.5 pr-2.5 pl-5 text-sm text-white shadow-lift">
            <span className="flex items-center gap-2">
              <span className="h-2 w-2 rounded-full bg-accent-400" />
              {changeCount} unsaved change{changeCount > 1 ? "s" : ""}
            </span>
            <button className="rounded-lg px-3 py-1.5 text-slate-300 transition-colors hover:bg-white/10 hover:text-white" onClick={discard} disabled={saving}>
              Discard
            </button>
            <button className="rounded-lg bg-accent-400 px-4 py-1.5 font-semibold text-ink-900 transition-colors hover:bg-accent-300 disabled:opacity-60" onClick={save} disabled={saving}>
              {saving ? "Saving…" : "Save and re-check"}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

// ================================================================== pieces

function Fact({ label, value }: { label: string; value: ReactNode }) {
  return (
    <div className="px-6 py-3">
      <dt className="text-xs text-slate-500">{label}</dt>
      <dd className="mt-0.5 text-sm font-semibold text-slate-800">{value}</dd>
    </div>
  );
}

function TotalRow({ label, value, strong = false, muted = false }: { label: string; value: string; strong?: boolean; muted?: boolean }) {
  return (
    <div className={cn("flex justify-between gap-4", muted && "text-slate-400", strong && "text-base font-bold text-slate-900")}>
      <dt>{label}</dt>
      <dd className="tabular-nums">{value}</dd>
    </div>
  );
}

/** One editable value with its confidence, source text, suggestion and server findings. */
function FieldInput({ label, type, value, required, changed, confidence, evidence, suggestion, issues, onChange }: {
  label: string;
  type: string;
  value: string;
  required: boolean;
  changed: boolean;
  confidence: number | undefined;
  evidence: string | undefined;
  suggestion: string | undefined;
  issues: Issue[];
  onChange: (value: string) => void;
}) {
  const hasError = issues.some((i) => i.severity === "ERROR");
  const missing = required && !value;
  return (
    <div>
      <div className="mb-1.5 flex items-center justify-between gap-2">
        <label className="flex min-w-0 items-center gap-1.5 text-xs font-medium whitespace-nowrap text-slate-700">
          {label}{required && <span className="text-red-400">*</span>}
          {changed && <span className="rounded bg-accent-300/40 px-1 text-[10px] font-semibold text-amber-800">edited</span>}
        </label>
        <Confidence value={confidence} />
      </div>
      <input
        className={cn(
          "input",
          type === "number" && "text-right tabular-nums",
          (hasError || missing) && "border-red-300 bg-red-50/40",
          changed && "border-accent-400 bg-amber-50/50",
        )}
        type={type}
        step={type === "number" ? "0.01" : undefined}
        value={value}
        placeholder="not found"
        onChange={(e) => onChange(e.target.value)}
      />
      {evidence && (
        <p className="mt-1.5 truncate text-xs text-slate-500" title={evidence}>
          <span className="text-slate-400">Source:</span> “{evidence}”
        </p>
      )}
      {suggestion && !value && (
        <p className="mt-1.5 rounded-md bg-amber-50 px-2 py-1 text-xs text-amber-800 ring-1 ring-amber-200">
          Suggested “{suggestion}”, but it was not found in the document.{" "}
          <button className="font-semibold underline" onClick={() => onChange(suggestion)}>Use anyway</button>
        </p>
      )}
      {issues.map((i, n) => (
        <p key={n} className={cn("mt-1.5 text-xs font-medium", i.severity === "ERROR" ? "text-red-600" : i.severity === "WARNING" ? "text-amber-700" : "text-sky-700")}>
          {i.message}
        </p>
      ))}
    </div>
  );
}

/**
 * Checks recomputed in the browser on every keystroke, so the reviewer sees at once
 * whether a correction makes the numbers add up. The server runs the full validation on save.
 */
function LiveChecks({ form, items, lineSum }: { form: FormValues; items: LineItem[]; lineSum: number }) {
  const subtotal = num(form.subtotal), tax = num(form.tax), total = num(form.total);
  type State = "ok" | "fail" | "na";

  const checks: { label: string; state: State; detail: string }[] = [];

  const missing = REQUIRED.filter((k) => !form[k]);
  checks.push({
    label: "Required fields filled",
    state: missing.length === 0 ? "ok" : "fail",
    detail: missing.length === 0 ? "Number, date, supplier and total are present" : `Missing: ${missing.map(fieldLabel).join(", ")}`,
  });

  if (subtotal !== null && total !== null) {
    const expected = subtotal + (tax ?? 0);
    checks.push({
      label: "Subtotal + tax = total",
      state: close(expected, total) ? "ok" : "fail",
      detail: `${money(subtotal)} + ${money(tax ?? 0)} = ${money(expected)}${close(expected, total) ? "" : `, but total is ${money(total)}`}`,
    });
  } else {
    checks.push({ label: "Subtotal + tax = total", state: "na", detail: "Needs subtotal and total" });
  }

  const target = subtotal ?? total;
  if (items.length > 0 && target !== null) {
    checks.push({
      label: "Lines add up",
      state: close(lineSum, target) ? "ok" : "fail",
      detail: `Lines ${money(lineSum)} vs ${subtotal !== null ? "subtotal" : "total"} ${money(target)}`,
    });
  } else {
    checks.push({ label: "Lines add up", state: "na", detail: items.length === 0 ? "No line items" : "Needs subtotal or total" });
  }

  const priced = items.filter((li) => num(li.quantity) !== null && num(li.unitPrice) !== null && num(li.amount) !== null);
  const wrong = priced.filter((li) => !close(num(li.quantity)! * num(li.unitPrice)!, num(li.amount)!));
  checks.push({
    label: "Qty × price = amount",
    state: priced.length === 0 ? "na" : wrong.length === 0 ? "ok" : "fail",
    detail: priced.length === 0 ? "No lines with quantity and price" : wrong.length === 0 ? `All ${priced.length} line(s) correct` : `${wrong.length} line(s) do not match`,
  });

  const style: Record<State, { icon: IconName; color: string; box: string }> = {
    ok: { icon: "check", color: "text-emerald-600", box: "border-emerald-200 bg-emerald-50/60" },
    fail: { icon: "error", color: "text-red-600", box: "border-red-200 bg-red-50/60" },
    na: { icon: "info", color: "text-slate-400", box: "border-stone-200 bg-sand-50" },
  };
  const passed = checks.filter((c) => c.state === "ok").length;

  return (
    <Card title="Quick checks" subtitle={`${passed} of ${checks.length} passed · updates as you type`} icon="shield">
      <ul className="grid gap-2 sm:grid-cols-2">
        {checks.map((c) => (
          <li key={c.label} className={cn("flex items-start gap-2.5 rounded-lg border px-3 py-2.5", style[c.state].box)}>
            <Icon name={style[c.state].icon} className={cn("mt-0.5 h-4.5 w-4.5 shrink-0", style[c.state].color)} strokeWidth={2} />
            <div className="min-w-0">
              <div className="text-sm font-medium text-slate-800">{c.label}</div>
              <div className="text-xs text-slate-500">{c.detail}</div>
            </div>
          </li>
        ))}
      </ul>
    </Card>
  );
}

function IssueList({ issues }: { issues: Issue[] }) {
  const style = {
    ERROR: { box: "border-red-200 bg-red-50", icon: "error" as const, color: "text-red-500", label: "Error" },
    WARNING: { box: "border-amber-200 bg-amber-50", icon: "warning" as const, color: "text-amber-600", label: "Warning" },
    INFO: { box: "border-stone-200 bg-sand-50", icon: "info" as const, color: "text-slate-500", label: "Note" },
  };
  return (
    <ul className="space-y-2">
      {issues.map((i, n) => {
        const st = style[i.severity] ?? style.INFO;
        return (
          <li key={n} className={cn("flex items-start gap-3 rounded-lg border px-3.5 py-2.5 text-sm", st.box)}>
            <Icon name={st.icon} className={cn("mt-0.5 h-4.5 w-4.5 shrink-0", st.color)} strokeWidth={2} />
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2 text-xs">
                <span className="font-semibold text-slate-700">{st.label}</span>
                <span className="font-mono text-[11px] text-slate-400">{i.code}</span>
              </div>
              <p className="mt-0.5 text-slate-700">{i.message}</p>
            </div>
          </li>
        );
      })}
    </ul>
  );
}
