import type { Metadata } from "next";
import { Inter } from "next/font/google";
import "./globals.css";

// cyrillic-ext covers the Sakha letters ҕ ҥ һ ө ү, used in the ru headlines.
const font = Inter({ subsets: ["latin", "cyrillic", "cyrillic-ext"] });

export const metadata: Metadata = {
  title: "App Store Screenshots",
  description: "Design and export App Store + Google Play screenshots.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body className={font.className}>{children}</body>
    </html>
  );
}
