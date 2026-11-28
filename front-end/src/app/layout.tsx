import type { Metadata } from "next";
import { Sidebar } from "@/components/Sidebar";
import "./globals.css";

export const metadata: Metadata = {
  title: "DocIntel – Invoice processing",
  description: "Upload invoices, extract and validate their data, and search processed documents.",
};

/** The frame around every page: dark sidebar on the left, scrollable content on the right. */
export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className="h-full antialiased">
      <body className="flex h-full text-slate-900">
        <Sidebar />
        <main className="min-w-0 flex-1 overflow-y-auto">
          <div className="mx-auto max-w-7xl px-6 py-8 lg:px-10">{children}</div>
        </main>
      </body>
    </html>
  );
}
