package com.example.financas.user.service;

import com.example.financas.shared.minio.MinioPhotoStorage;
import com.example.financas.auth.service.AuthService;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SavePhotoServiceTest {

    private static final String PUBLIC_URL = "http://localhost:9000";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'};

    @Mock
    private UserRepository userRepository;
    @Mock
    private MinioClient minioClient;
    @Mock
    private AuthService authService;

    private SavePhotoService service;
    private UUID userId;
    private User user;

    @BeforeEach
    void setUp() {
        service = new SavePhotoService(userRepository, new MinioPhotoStorage(minioClient, PUBLIC_URL + "/", true), authService);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
    }

    @Test
    void deletePhotos_removesEveryObjectUnderTheUserPrefix() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
        io.minio.messages.Item a = mock(io.minio.messages.Item.class);
        io.minio.messages.Item b = mock(io.minio.messages.Item.class);
        when(a.objectName()).thenReturn("profile-pictures/user_" + userId + "/a.png");
        when(b.objectName()).thenReturn("profile-pictures/user_" + userId + "/b.jpg");
        io.minio.Result<io.minio.messages.Item> ra = mock(io.minio.Result.class);
        io.minio.Result<io.minio.messages.Item> rb = mock(io.minio.Result.class);
        when(ra.get()).thenReturn(a);
        when(rb.get()).thenReturn(b);
        when(minioClient.listObjects(any(io.minio.ListObjectsArgs.class))).thenReturn(java.util.List.of(ra, rb));

        service.deletePhotos(userId);

        verify(minioClient, times(2)).removeObject(any(io.minio.RemoveObjectArgs.class));
    }

    @Test
    void deletePhotos_withoutBucket_doesNothing() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);

        service.deletePhotos(userId);

        verify(minioClient, never()).listObjects(any(io.minio.ListObjectsArgs.class));
    }

    @Test
    void deletePhotos_minioFailure_throwsExternalServiceException() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenThrow(new java.io.IOException("down"));

        assertThrows(com.example.financas.shared.exception.ExternalServiceException.class, () -> service.deletePhotos(userId));
    }

    @Test
    void updateUserPhoto_deletedUser_throwsNotFound() {
        user.setDeletedAt(java.time.Instant.parse("2026-12-10T00:00:00Z"));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        assertThrows(NotFoundException.class, () -> service.updateUserPhoto(userId, file("a.png", "image/png", PNG), user));
    }

    private MockMultipartFile file(String name, String contentType, byte[] bytes) {
        return new MockMultipartFile("photo", name, contentType, bytes);
    }

    @Test
    void updateUserPhoto_validPng_savesUrlWithPublicUrl() throws Exception {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);

        String url = service.updateUserPhoto(userId, file("profile.png", "image/png", PNG), user);

        assertTrue(url.startsWith(PUBLIC_URL + "/financas-archives/profile-pictures/user_" + userId + "/"));
        assertFalse(url.contains("//financas"));
        assertTrue(url.endsWith(".png"));
        assertEquals(url, user.getPhotoUrl());
        verify(authService).validateUser(userId, user);
        verify(minioClient).makeBucket(any());
        verify(minioClient).putObject(any(PutObjectArgs.class));
        verify(userRepository).save(user);
    }

    @Test
    void updateUserPhoto_publicUrlWithoutBucket_omitsBucketFromPath() throws Exception {
        SavePhotoService withoutBucket = new SavePhotoService(userRepository,
                new MinioPhotoStorage(minioClient, PUBLIC_URL, false), authService);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        String url = withoutBucket.updateUserPhoto(userId, file("a.png", "image/png", PNG), user);

        assertTrue(url.startsWith(PUBLIC_URL + "/profile-pictures/user_" + userId + "/"));
    }

    @Test
    void updateUserPhoto_validJpegAndWebp_areAccepted() throws Exception {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        assertTrue(service.updateUserPhoto(userId, file("a.JPEG", "image/jpeg", JPEG), user).endsWith(".jpg"));
        assertTrue(service.updateUserPhoto(userId, file("a.webp", "image/webp", WEBP), user).endsWith(".webp"));
        verify(minioClient, never()).makeBucket(any());
    }

    @Test
    void updateUserPhoto_otherUser_throwsForbiddenAndDoesNotCallMinio() throws Exception {
        User other = new User();
        other.setId(UUID.randomUUID());
        doThrow(new ForbiddenException("Acess denied")).when(authService).validateUser(userId, other);

        assertThrows(ForbiddenException.class,
                () -> service.updateUserPhoto(userId, file("a.png", "image/png", PNG), other));

        verifyNoInteractions(minioClient);
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUserPhoto_adminForOtherUser_updatesPhoto() throws Exception {
        User admin = new User();
        admin.setId(UUID.randomUUID());
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        String url = service.updateUserPhoto(userId, file("a.png", "image/png", PNG), admin);

        assertEquals(url, user.getPhotoUrl());
        verify(userRepository).save(user);
    }

    @Test
    void updateUserPhoto_userNotFound_throwsNotFound() throws Exception {
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class,
                () -> service.updateUserPhoto(userId, file("a.png", "image/png", PNG), user));

        verifyNoInteractions(minioClient);
        verify(userRepository, never()).save(any());
    }

    private void assertBadRequest(MockMultipartFile f) throws Exception {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        assertThrows(BadRequestException.class, () -> service.updateUserPhoto(userId, f, user));
        verifyNoInteractions(minioClient);
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUserPhoto_exeExtension_throwsBadRequest() throws Exception {
        assertBadRequest(file("malware.exe", "application/octet-stream", PNG));
    }

    @Test
    void updateUserPhoto_textPlainContentType_throwsBadRequest() throws Exception {
        assertBadRequest(file("a.png", "text/plain", PNG));
    }

    @Test
    void updateUserPhoto_noExtension_throwsBadRequest() throws Exception {
        assertBadRequest(file("avatar", "image/png", PNG));
    }

    @Test
    void updateUserPhoto_nullFilename_throwsBadRequest() throws Exception {
        assertBadRequest(new MockMultipartFile("photo", null, "image/png", PNG) {
            @Override
            public String getOriginalFilename() {
                return null;
            }
        });
    }

    @Test
    void updateUserPhoto_pngNameWithWrongMagicBytes_throwsBadRequest() throws Exception {
        assertBadRequest(file("a.png", "image/png", "image-content".getBytes()));
    }

    @Test
    void updateUserPhoto_jpegContentDeclaredAsPng_throwsBadRequest() throws Exception {
        assertBadRequest(file("a.png", "image/png", JPEG));
    }

    @Test
    void updateUserPhoto_emptyFile_throwsBadRequest() throws Exception {
        assertBadRequest(file("a.png", "image/png", new byte[0]));
    }

    @Test
    void updateUserPhoto_minioFailure_throwsExternalServiceException() throws Exception {
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenThrow(new RuntimeException("down"));

        assertThrows(com.example.financas.shared.exception.ExternalServiceException.class,
                () -> service.updateUserPhoto(userId, file("a.png", "image/png", PNG), user));
        verify(userRepository, never()).save(any());
    }
}
