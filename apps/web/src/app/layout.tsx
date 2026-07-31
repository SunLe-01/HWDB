import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "HuaweiDB 企业智能问数",
  description: "受控、可追溯的企业智能问数工作台",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="zh-CN">
      <body>{children}</body>
    </html>
  );
}
