"use client";

import React, { useEffect, useRef, useState } from "react";
import { Camera, Loader2 } from "lucide-react";
import { validateAvatarFile } from "@/lib/validation";

export interface AvatarUploaderProps {
  currentImageUrl?: string | null;
  fullName?: string;
  size?: "md" | "lg";
  uploading?: boolean;
  disabled?: boolean;
  onSelect: (file: File, previewUrl: string) => void;
}

function getInitials(fullName?: string): string {
  const cleaned = (fullName ?? "").trim();
  if (!cleaned) return "KH";
  const parts = cleaned.split(/\s+/);
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

export function AvatarUploader({
  currentImageUrl,
  fullName,
  size = "lg",
  uploading = false,
  disabled = false,
  onSelect,
}: AvatarUploaderProps) {
  const inputRef = useRef<HTMLInputElement | null>(null);
  const [localPreview, setLocalPreview] = useState<string | null>(null);
  const [imgFailed, setImgFailed] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setImgFailed(false);
  }, [currentImageUrl, localPreview]);

  useEffect(() => {
    return () => {
      if (localPreview) {
        URL.revokeObjectURL(localPreview);
      }
    };
  }, [localPreview]);

  const activeSrc = localPreview || currentImageUrl || null;
  const showImage = Boolean(activeSrc) && !imgFailed;
  const dimensionClass = size === "md" ? "h-20 w-20 text-lg" : "h-24 w-24 text-xl";

  function handleFileChange(event: React.ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0] ?? null;
    event.target.value = "";
    if (!file) return;

    const validationError = validateAvatarFile(file);
    if (validationError) {
      setError(validationError);
      return;
    }

    setError(null);
    if (localPreview) {
      URL.revokeObjectURL(localPreview);
    }
    const objectUrl = URL.createObjectURL(file);
    setLocalPreview(objectUrl);
    onSelect(file, objectUrl);
  }

  return (
    <div className="flex flex-col items-center gap-2.5">
      <div
        className={`relative flex ${dimensionClass} items-center justify-center overflow-hidden rounded-full border-2 border-[#00B5AD]/30 bg-[#E6F8F7] font-bold text-[#007F79] shadow-sm`}
      >
        {showImage ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img
            src={activeSrc as string}
            alt={fullName ? `Ảnh đại diện của ${fullName}` : "Ảnh đại diện"}
            onError={() => setImgFailed(true)}
            className="h-full w-full object-cover"
          />
        ) : (
          <span>{getInitials(fullName)}</span>
        )}

        {uploading && (
          <div className="absolute inset-0 flex items-center justify-center bg-white/75">
            <Loader2 className="h-6 w-6 animate-spin text-[#00B5AD]" />
          </div>
        )}
      </div>

      <input
        ref={inputRef}
        type="file"
        accept=".jpg,.jpeg,.png,.webp"
        onChange={handleFileChange}
        disabled={disabled || uploading}
        className="hidden"
      />

      <button
        type="button"
        disabled={disabled || uploading}
        onClick={() => inputRef.current?.click()}
        className="inline-flex items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-white px-3 py-1.5 text-xs font-semibold text-[#0F172A] shadow-xs transition hover:border-[#00B5AD] hover:bg-[#F0FBFA] hover:text-[#007F79] disabled:cursor-not-allowed disabled:opacity-60"
      >
        <Camera className="h-3.5 w-3.5 text-[#00B5AD]" />
        <span>{showImage ? "Đổi ảnh" : "Chọn ảnh"}</span>
      </button>

      {error && (
        <p className="max-w-[240px] text-center text-xs font-medium text-[#EF4444]">
          {error}
        </p>
      )}
    </div>
  );
}
