"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  AlertCircle,
  Home,
  Loader2,
  MapPin,
  RefreshCw,
  Route,
  User,
} from "lucide-react";
import { ApiError, apiRequest } from "@/lib/api";
import type {
  CustomerAppOverview,
  CustomerAppTrip,
  CustomerStationWithVehicles,
} from "@/types/kiosk";
import { HomeTab } from "@/components/mobile/HomeTab";
import { StationsTab } from "@/components/mobile/StationsTab";
import { TripsTab } from "@/components/mobile/TripsTab";
import { AccountTab } from "@/components/mobile/AccountTab";

type MobileTab = "home" | "stations" | "trips" | "account";

const TAB_ITEMS: Array<{
  id: MobileTab;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
}> = [
  { id: "home", label: "Trang chủ", icon: Home },
  { id: "stations", label: "Trạm xe", icon: MapPin },
  { id: "trips", label: "Chuyến đi", icon: Route },
  { id: "account", label: "Tài khoản", icon: User },
];

export default function CustomerMobileAppPage() {
  const router = useRouter();
  const [activeTab, setActiveTab] = useState<MobileTab>("home");
  const [overview, setOverview] = useState<CustomerAppOverview | null>(null);
  const [stations, setStations] = useState<CustomerStationWithVehicles[]>([]);
  const [trips, setTrips] = useState<CustomerAppTrip[]>([]);
  const [initialLoading, setInitialLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [avatarVersion, setAvatarVersion] = useState(1);
  const [userCoords, setUserCoords] = useState<{ lat: number; lng: number } | null>(null);
  const userCoordsRef = useRef<{ lat: number; lng: number } | null>(null);

  const buildStationsUrl = useCallback(
    (coords: { lat: number; lng: number } | null) =>
      coords
        ? `/api/customer/stations?lat=${encodeURIComponent(coords.lat)}&lng=${encodeURIComponent(coords.lng)}`
        : "/api/customer/stations",
    []
  );

  const loadAll = useCallback(
    async (isInitial: boolean) => {
      if (isInitial) {
        setInitialLoading(true);
      } else {
        setRefreshing(true);
      }
      setErrorMessage(null);
      try {
        const meData = await apiRequest<CustomerAppOverview>(
          "customer",
          "GET",
          "/api/customer/me"
        );
        setOverview(meData);
        setAvatarVersion((v) => v + 1);

        const [stationsData, tripsData] = await Promise.all([
          apiRequest<CustomerStationWithVehicles[]>(
            "customer",
            "GET",
            buildStationsUrl(userCoordsRef.current)
          ),
          apiRequest<CustomerAppTrip[]>(
            "customer",
            "GET",
            "/api/customer/trips"
          ),
        ]);
        setStations(stationsData ?? []);
        setTrips(tripsData ?? []);
      } catch (err) {
        if (err instanceof ApiError && err.status === 401) {
          router.replace("/app/login");
          return;
        }
        setErrorMessage(
          err instanceof Error
            ? err.message
            : "Không thể tải dữ liệu tài khoản. Vui lòng thử lại."
        );
      } finally {
        setInitialLoading(false);
        setRefreshing(false);
      }
    },
    [router, buildStationsUrl]
  );

  useEffect(() => {
    void loadAll(true);
  }, [loadAll]);

  const refreshStations = useCallback(
    async (coordsOverride?: { lat: number; lng: number } | null) => {
      const coordsToUse =
        coordsOverride !== undefined ? coordsOverride : userCoords;
      setRefreshing(true);
      try {
        const data = await apiRequest<CustomerStationWithVehicles[]>(
          "customer",
          "GET",
          buildStationsUrl(coordsToUse)
        );
        setStations(data ?? []);
      } catch (err) {
        if (err instanceof ApiError && err.status === 401) {
          router.replace("/app/login");
          return;
        }
      } finally {
        setRefreshing(false);
      }
    },
    [router, buildStationsUrl, userCoords]
  );

  const refreshTrips = useCallback(async () => {
    setRefreshing(true);
    try {
      const [meData, tripsData] = await Promise.all([
        apiRequest<CustomerAppOverview>("customer", "GET", "/api/customer/me"),
        apiRequest<CustomerAppTrip[]>("customer", "GET", "/api/customer/trips"),
      ]);
      setOverview(meData);
      setTrips(tripsData ?? []);
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        router.replace("/app/login");
        return;
      }
    } finally {
      setRefreshing(false);
    }
  }, [router]);

  async function handleLogout() {
    await apiRequest<boolean>(
      "customer",
      "POST",
      "/api/customer-auth/logout"
    ).catch(() => {});
    router.replace("/app/login");
  }

  if (initialLoading) {
    return (
      <div className="mx-auto flex min-h-screen w-full max-w-md flex-col items-center justify-center bg-[#F5F7F9] px-6 text-center shadow-sm">
        <span className="flex h-12 w-12 items-center justify-center rounded-2xl bg-[#00B5AD] text-white shadow-sm">
          <Loader2 className="h-6 w-6 animate-spin" />
        </span>
        <p className="mt-4 text-sm font-semibold text-[#0F172A]">
          Đang tải ứng dụng Xanh-SM...
        </p>
        <p className="mt-1 text-xs text-[#64748B]">
          Vui lòng chờ trong giây lát
        </p>
      </div>
    );
  }

  return (
    <div className="mx-auto flex min-h-screen w-full max-w-md flex-col bg-[#F5F7F9] shadow-sm">
      {/* Sticky Top Bar */}
      <header className="sticky top-0 z-20 flex items-center justify-between border-b border-[#E2E8F0] bg-white/95 px-4 py-3 backdrop-blur-md">
        <div className="flex items-center gap-2.5">
          <span
            className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#00B5AD] text-white shadow-sm"
            aria-hidden="true"
          >
            <svg
              width="18"
              height="18"
              viewBox="0 0 24 24"
              fill="none"
              xmlns="http://www.w3.org/2000/svg"
            >
              <path
                d="M13.5 2.5L5 13.5H11.5L10.5 21.5L19 10.5H12.5L13.5 2.5Z"
                fill="currentColor"
                stroke="currentColor"
                strokeWidth="1.2"
                strokeLinejoin="round"
              />
            </svg>
          </span>
          <div>
            <h1 className="text-base font-bold leading-tight tracking-tight text-[#0F172A]">
              Xanh-<span className="text-[#00B5AD]">SM</span>
            </h1>
            <p className="text-[11px] font-medium text-[#64748B]">
              Ứng dụng Khách Hàng
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => void loadAll(false)}
            disabled={refreshing}
            aria-label="Làm mới dữ liệu"
            className="flex h-9 w-9 items-center justify-center rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] text-[#475569] transition hover:bg-[#E6F8F7] hover:text-[#007F79] disabled:opacity-60"
          >
            <RefreshCw
              className={`h-4 w-4 ${refreshing ? "animate-spin" : ""}`}
            />
          </button>
          <Link
            href="/"
            className="rounded-xl bg-[#E6F8F7] px-2.5 py-1.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D5F3F1]"
          >
            Kiosk
          </Link>
        </div>
      </header>

      {/* Main Scrollable Content */}
      <main className="flex-1 px-4 pb-24 pt-4">
        {errorMessage && (
          <div
            role="alert"
            className="mb-4 flex items-start justify-between gap-2 rounded-2xl border border-[#FECACA] bg-[#FEF2F2] px-3.5 py-3 text-xs text-[#B91C1C]"
          >
            <div className="flex items-start gap-2">
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{errorMessage}</span>
            </div>
            <button
              type="button"
              onClick={() => void loadAll(false)}
              className="shrink-0 font-semibold underline"
            >
              Thử lại
            </button>
          </div>
        )}

        {overview && activeTab === "home" && (
          <HomeTab
            overview={overview}
            avatarVersion={avatarVersion}
            onGoToStations={() => setActiveTab("stations")}
            onGoToTrips={() => setActiveTab("trips")}
          />
        )}

        {overview && activeTab === "stations" && (
          <StationsTab
            stations={stations}
            loading={refreshing}
            userCoords={userCoords}
            onLocate={(coords) => {
              userCoordsRef.current = coords;
              setUserCoords(coords);
              void refreshStations(coords);
            }}
            onRefresh={() => void refreshStations()}
          />
        )}

        {overview && activeTab === "trips" && (
          <TripsTab
            trips={trips}
            loading={refreshing}
            onRefresh={() => void refreshTrips()}
          />
        )}

        {overview && activeTab === "account" && (
          <AccountTab
            overview={overview}
            avatarVersion={avatarVersion}
            onOverviewUpdated={(updated) => {
              setOverview(updated);
              setAvatarVersion((v) => v + 1);
            }}
            onLogout={handleLogout}
          />
        )}
      </main>

      {/* Fixed 4-Tab Bottom Navigation Bar */}
      <nav
        aria-label="Điều hướng ứng dụng"
        className="fixed bottom-0 left-0 right-0 z-30 mx-auto max-w-md border-t border-[#E2E8F0] bg-white/95 px-2 py-2 backdrop-blur-md"
      >
        <div className="grid grid-cols-4 gap-1">
          {TAB_ITEMS.map((item) => {
            const Icon = item.icon;
            const active = activeTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setActiveTab(item.id)}
                aria-current={active ? "page" : undefined}
                className={`flex flex-col items-center justify-center gap-1 rounded-2xl py-2 text-[11px] font-semibold transition ${
                  active
                    ? "bg-[#E6F8F7] text-[#007F79]"
                    : "text-[#64748B] hover:bg-[#F5F7F9] hover:text-[#0F172A]"
                }`}
              >
                <Icon
                  className={`h-5 w-5 ${
                    active ? "text-[#00B5AD]" : "text-[#64748B]"
                  }`}
                />
                <span>{item.label}</span>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}
