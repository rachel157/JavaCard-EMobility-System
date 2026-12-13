import { XanhHeader } from "@/components/XanhHeader";

export default function HomePage() {
  return (
    <div className="min-h-screen bg-[#F5F7F9]">
      <XanhHeader scopeLabel="Trạm Khách Hàng" />
      <main className="mx-auto max-w-4xl px-4 py-12 sm:px-6">
        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-8 text-center shadow-xs">
          <h1 className="text-2xl font-bold text-[#0F172A]">
            Chào mừng đến với Xanh-SM
          </h1>
          <p className="mt-2 text-sm text-[#475569]">
            Hệ thống thuê xe điện thông minh bằng thẻ thành viên đang được khởi tạo.
          </p>
        </div>
      </main>
    </div>
  );
}
