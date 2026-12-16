# ADR-005: Uso de MinIO para armazenamento de arquivos de usuário (foto de perfil)

## Status
Aceito

## Contexto
O escopo original (RF-02) previa o campo "Foto" no cadastro de usuário como "URL ou arquivo", sem especificar onde ou como o arquivo seria armazenado caso o upload fosse feito diretamente pelo usuário. O back-end atual implementa upload binário de foto de perfil via endpoint `PATCH /users/{id}/photo` (`UserController`), processado por `SavePhotoService` e persistido em um serviço de armazenamento de objetos compatível com S3: MinIO, configurado em `MinioConfig` (cliente `io.minio:minio`) com endpoint e credenciais via variáveis de ambiente (`MINIO_URL`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`).

## Decisão
Arquivos binários enviados por usuários (iniciando pela foto de perfil) serão armazenados em um bucket MinIO self-hosted, compatível com a API S3, em vez de salvos diretamente no sistema de arquivos da aplicação ou enviados a um provedor de nuvem pago (ex.: AWS S3, Cloudinary). A entidade `User` armazena apenas a referência (`photoUrl`) ao objeto, não o binário.

## Consequências
**Ganhos:**
- Desacoplamento entre a camada de aplicação e o armazenamento de arquivos, permitindo escalar ou trocar o backend de armazenamento (self-hosted para um provedor cloud S3-compatible) sem alterar a lógica de negócio.
- Custo operacional previsível por ser self-hosted, adequado à fase atual do projeto (MVP).
- Compatibilidade com o padrão S3, amplamente suportado por bibliotecas e ferramentas de observabilidade/backup.

**Custos e limitações aceitas:**
- Responsabilidade adicional de operação de infraestrutura (disponibilidade, backup e segurança do serviço MinIO) passa a ser do próprio time, diferente de um serviço gerenciado.
- Em 16/12/2026, o nome do bucket (`financas-archives`) é fixo em `SavePhotoService` (criado automaticamente caso não exista) e a URL persistida em `photoUrl` é montada com host fixo (`http://localhost:9000/...`), sem derivar de `MINIO_URL`; além disso, o código não configura política de acesso público ao bucket. Portanto a URL só é utilizável em ambiente local, e parametrizar o endereço público e a política de acesso (ou servir via URL assinada) é débito pendente antes de qualquer deploy.
- Essa decisão não constava explicitamente no PDF de escopo original, que não detalhava a estratégia de armazenamento de arquivos; este ADR formaliza retroativamente a decisão já observável no código.
