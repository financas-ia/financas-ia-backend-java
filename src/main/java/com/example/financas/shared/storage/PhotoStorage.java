package com.example.financas.shared.storage;

import java.io.InputStream;

/**
 * Armazenamento das fotos de perfil. {@code storage.provider} escolhe a implementacao: {@code minio} (padrao, ambiente
 * local) ou {@code supabase} (API do Supabase Storage).
 */
public interface PhotoStorage {

    String BUCKET_NAME = "financas-archives";

    /** Grava o objeto e devolve a URL publica dele. */
    String upload(String path, InputStream content, long size, String contentType) throws Exception;

    /** Apaga todos os objetos da pasta (termina em "/"). Sem objetos, nao faz nada. */
    void deleteAll(String folder) throws Exception;
}
