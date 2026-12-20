package com.example.financas.user.service;

import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Purga da conta (trilha B): garante a remocao das fotos de perfil no MinIO (a remocao do pedido de exclusao e best-effort).
 * Falha no MinIO desfaz a purga do usuario, que e tentada de novo no proximo ciclo do job.
 */
@Component
public class UserPhotoEraser implements UserDataEraser {

    private final SavePhotoService savePhotoService;

    public UserPhotoEraser(SavePhotoService savePhotoService) {
        this.savePhotoService = savePhotoService;
    }

    @Override
    public void erase(UUID userId) {
        this.savePhotoService.deletePhotos(userId);
    }
}
