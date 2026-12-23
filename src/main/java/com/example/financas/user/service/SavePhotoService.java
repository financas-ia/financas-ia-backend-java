package com.example.financas.user.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.shared.storage.PhotoStorage;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

@Service
public class SavePhotoService {

    private static final int HEADER_SIZE = 12;

    private enum ImageType {
        JPEG("image/jpeg", ".jpg"),
        PNG("image/png", ".png"),
        WEBP("image/webp", ".webp");

        private final String contentType;
        private final String extension;

        ImageType(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }
    }

    private final UserRepository userRepository;
    private final PhotoStorage photoStorage;
    private final AuthService authService;

    public SavePhotoService(UserRepository userRepository, PhotoStorage photoStorage, AuthService authService) {
        this.userRepository = userRepository;
        this.photoStorage = photoStorage;
        this.authService = authService;
    }

    @Transactional
    public String updateUserPhoto(UUID userId, MultipartFile photo, User authenticatedUser) {
        authService.validateUser(userId, authenticatedUser);

        User user = userRepository.findById(userId)
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new NotFoundException("Not found User"));

        ImageType type = validateImage(photo);

        String archivePath = "profile-pictures/user_" + userId + "/" + UUID.randomUUID() + type.extension;

        String url;
        try (InputStream in = photo.getInputStream()) {
            url = photoStorage.upload(archivePath, in, photo.getSize(), type.contentType);
        } catch (Exception e) {
            throw new ExternalServiceException("Error storing profile photo", e);
        }

        user.setPhotoUrl(url);
        userRepository.save(user);
        return url;
    }

    /**
     * Remove todas as fotos de perfil do usuario no armazenamento (cada upload gera um objeto novo, entao apaga a pasta).
     * Nao mexe no banco. Falha vira {@link ExternalServiceException}.
     */
    public void deletePhotos(UUID userId) {
        try {
            photoStorage.deleteAll("profile-pictures/user_" + userId + "/");
        } catch (Exception e) {
            throw new ExternalServiceException("Error removing profile photos", e);
        }
    }

    private ImageType validateImage(MultipartFile photo) {
        if (photo == null || photo.isEmpty()) {
            throw new BadRequestException("Photo file is required");
        }

        String contentType = photo.getContentType() == null ? "" : photo.getContentType().toLowerCase(Locale.ROOT);
        ImageType byContentType = Arrays.stream(ImageType.values())
                .filter(t -> t.contentType.equals(contentType))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("Unsupported file type. Allowed: jpeg, png, webp"));

        ImageType byExtension = typeFromExtension(photo.getOriginalFilename());

        byte[] header = readHeader(photo);
        ImageType byMagic = detectByMagicBytes(header);

        if (byMagic == null || byMagic != byContentType || byMagic != byExtension) {
            throw new BadRequestException("File content does not match an allowed image type");
        }
        return byMagic;
    }

    private ImageType typeFromExtension(String filename) {
        if (filename == null) {
            throw new BadRequestException("File name is required");
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            throw new BadRequestException("File must have an extension");
        }
        return switch (filename.substring(dot + 1).toLowerCase(Locale.ROOT)) {
            case "jpg", "jpeg" -> ImageType.JPEG;
            case "png" -> ImageType.PNG;
            case "webp" -> ImageType.WEBP;
            default -> throw new BadRequestException("Unsupported file extension. Allowed: jpg, jpeg, png, webp");
        };
    }

    private byte[] readHeader(MultipartFile photo) {
        try (InputStream in = photo.getInputStream()) {
            return in.readNBytes(HEADER_SIZE);
        } catch (IOException e) {
            throw new BadRequestException("Could not read the uploaded file");
        }
    }

    private ImageType detectByMagicBytes(byte[] h) {
        if (h.length >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) {
            return ImageType.JPEG;
        }
        if (h.length >= 8 && (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
                && h[4] == 0x0D && h[5] == 0x0A && h[6] == 0x1A && h[7] == 0x0A) {
            return ImageType.PNG;
        }
        if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') {
            return ImageType.WEBP;
        }
        return null;
    }
}
