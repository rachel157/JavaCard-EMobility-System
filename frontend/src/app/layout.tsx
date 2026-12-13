import type { Metadata } from "next";
import { Be_Vietnam_Pro } from "next/font/google";
import "./globals.css";

const beVietnamPro = Be_Vietnam_Pro({
  subsets: ["latin", "vietnamese"],
  weight: ["400", "500", "600", "700"],
  variable: "--font-be-vietnam-pro",
  display: "swap",
});

export const metadata: Metadata = {
  title: "Xanh-SM — Hệ thống Thuê Xe Điện",
  description: "Hệ thống quản lý thẻ thành viên và thuê xe điện thông minh Xanh-SM.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="vi" className={beVietnamPro.variable}>
      <body className="min-h-screen bg-[#F5F7F9] text-[#0F172A] antialiased">
        {children}
      </body>
    </html>
  );
}
