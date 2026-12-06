import type { Metadata, Viewport } from "next";
import { Cairo } from "next/font/google";
import "./globals.css";

const cairo = Cairo({
  variable: "--font-cairo",
  subsets: ["arabic", "latin"],
});

export const metadata: Metadata = {
  title: "Path TV — قنوات العالم مجاناً",
  description: "شاهد آلاف القنوات التلفزيونية المجانية من جميع دول العالم بثاً مباشراً.",
  manifest: `${process.env.NEXT_PUBLIC_BASE_PATH || ""}/manifest.webmanifest`,
  // Don't tell stream servers which page is playing them (privacy), the same as the
  // Android app and media players. Some servers refuse a foreign page but allow this.
  referrer: "no-referrer",
};

export const viewport: Viewport = {
  themeColor: "#0b0f17",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="ar" dir="rtl" className={`${cairo.variable} h-full antialiased`}>
      <body className="min-h-full">{children}</body>
    </html>
  );
}
