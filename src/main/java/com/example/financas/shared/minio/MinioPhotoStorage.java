package com.example.financas.shared.minio;

import com.example.financas.shared.storage.PhotoStorage;
import io.minio.BucketExistsArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.InputStream;

@Component
@ConditionalOnProperty(name = "storage.provider", havingValue = "minio", matchIfMissing = true)
public class MinioPhotoStorage implements PhotoStorage {

    private final MinioClient minioClient;
    private final String publicUrl;
    private final boolean includeBucketInUrl;

    public MinioPhotoStorage(MinioClient minioClient,
                             @Value("${minio.public-url}") String publicUrl,
                             @Value("${minio.public-include-bucket:true}") boolean includeBucketInUrl) {
        this.minioClient = minioClient;
        this.publicUrl = publicUrl;
        this.includeBucketInUrl = includeBucketInUrl;
    }

    @Override
    public String upload(String path, InputStream content, long size, String contentType) throws Exception {
        if (!minioClient.bucketExists(BucketExistsArgs.builder().bucket(BUCKET_NAME).build())) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(BUCKET_NAME).build());
        }
        minioClient.putObject(PutObjectArgs.builder()
                .bucket(BUCKET_NAME)
                .object(path)
                .stream(content, size, -1)
                .contentType(contentType)
                .build());

        String base = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        // Dominio publico ligado direto ao bucket (ex.: Cloudflare R2) nao leva o nome do bucket no caminho.
        return base + (includeBucketInUrl ? "/" + BUCKET_NAME : "") + "/" + path;
    }

    @Override
    public void deleteAll(String folder) throws Exception {
        if (!minioClient.bucketExists(BucketExistsArgs.builder().bucket(BUCKET_NAME).build())) {
            return;
        }
        Iterable<Result<Item>> objects = minioClient.listObjects(
                ListObjectsArgs.builder().bucket(BUCKET_NAME).prefix(folder).recursive(true).build());
        for (Result<Item> result : objects) {
            minioClient.removeObject(RemoveObjectArgs.builder().bucket(BUCKET_NAME).object(result.get().objectName()).build());
        }
    }
}
