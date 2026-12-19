package com.xanhsm.service;

public interface AvatarStorageService {

    boolean isEnabled();

    String uploadAvatar(String keyPrefix, byte[] jpegBytes);

    void deleteByUrl(String avatarUrl);
}
