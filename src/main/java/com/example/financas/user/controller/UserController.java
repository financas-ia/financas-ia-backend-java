package com.example.financas.user.controller;

import com.example.financas.auth.domain.dto.CurrentPasswordDTO;
import com.example.financas.auth.security.AuthAttemptService;
import com.example.financas.auth.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import com.example.financas.user.domain.dto.CreateUserDTO;
import com.example.financas.user.domain.dto.UpdateUserDTO;
import com.example.financas.user.domain.dto.UserFilterDTO;
import com.example.financas.user.domain.dto.UserResponseDTO;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.service.AccountDeletionService;
import com.example.financas.user.service.SavePhotoService;
import com.example.financas.user.service.UserService;
import com.example.financas.user.service.UserStatusService;
import com.example.financas.user.domain.dto.UpdateUserStatusDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/users")
@Tag(name = "Usuários", description = "Endpoints para gerenciamento de usuários")
public class UserController {

    private final UserService userService;
    private final SavePhotoService savePhotoService;
    private final AccountDeletionService accountDeletionService;
    private final UserStatusService userStatusService;
    private final AuthAttemptService authAttemptService;
    private final ClientIpResolver clientIpResolver;

    public UserController(UserService userService, SavePhotoService savePhotoService,
                          AccountDeletionService accountDeletionService, UserStatusService userStatusService,
                          AuthAttemptService authAttemptService, ClientIpResolver clientIpResolver) {
        this.authAttemptService = authAttemptService;
        this.clientIpResolver = clientIpResolver;
        this.userService = userService;
        this.savePhotoService = savePhotoService;
        this.accountDeletionService = accountDeletionService;
        this.userStatusService = userStatusService;
    }

    @PostMapping()
    @Operation(summary = "Cria os usuarios", description = "Recebe um DTO de criação de usuarios e retorna a entidade criada sem a senha. E-mail e case-insensitive (guardado em minusculas); CPF aceito com ou sem mascara e devolvido mascarado (***.DDD.DDD-**)")
    @ApiResponse(responseCode = "201", description = "Usuario criado com sucesso")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "409", description = "Email ou CPF ja está em uso")
    @ApiResponse(responseCode = "429", description = "Muitos cadastros deste IP; veja o cabecalho Retry-After")
    public ResponseEntity<UserResponseDTO> create(@RequestBody @Valid CreateUserDTO createUserDTO,
                                                  HttpServletRequest request) {
        this.authAttemptService.checkAndRecordSignup(this.clientIpResolver.resolve(request));
        UserResponseDTO newUser = this.userService.createUser(createUserDTO);
        return ResponseEntity.status(HttpStatus.CREATED).body(newUser);
    }

    @PatchMapping("/{id}/photo")
    @Operation(summary = "Adiciona foto de perfil do usuario", description = "Recebe o id do usuario e adiciona a sua foto de perfil." +
            "Somente o dono da conta e um admin podem acessar")
    @ApiResponse(responseCode = "200", description = "Foto adicionada com sucesso")
    @ApiResponse(responseCode = "400", description = "Arquivo inválido: apenas jpeg, png e webp, com conteúdo compatível")
    @ApiResponse(responseCode = "401", description = "Usuario não autenticado")
    @ApiResponse(responseCode = "403", description = "Usuario não possui autorização para acessar a rota")
    @ApiResponse(responseCode = "404", description = "Usuario com o id repassado não foi encontrado")
    @ApiResponse(responseCode = "413", description = "Arquivo maior que o limite de 5 MB")
    public ResponseEntity<String> uploadPhoto(@PathVariable UUID id, @RequestParam("photo") MultipartFile photo,
                                              @AuthenticationPrincipal User user) {
        savePhotoService.updateUserPhoto(id, photo, user);
        return ResponseEntity.ok().build();
    }


    @GetMapping("/{id}")
    @Operation(summary = "Busca um usuario por id",
            description = "Recebe o id do usuario e retorna suas informações (CPF mascarado)," +
                        " somente o dono da conta e um admin podem acessar")
    @ApiResponse(responseCode = "200", description = "Usuario encontrado e retornado")
    @ApiResponse(responseCode = "404", description = "Usuario não encontrado")
    @ApiResponse(responseCode = "403", description = "Usuario não possui autorização para acessar a rota")
    public ResponseEntity<UserResponseDTO> getUserById(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        UserResponseDTO userResponse = this.userService.getUserById(id, user);
        return ResponseEntity.ok(userResponse);
    }

    @GetMapping()
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Retorna todos os usuarios",
            description = "Retorna todos os usuarios do Banco de Dados." +
                        " Somente Admins podem acessar." +
                        " Os filtros name e email buscam por trecho, sem diferenciar maiúsculas," +
                        " e todos os filtros informados são combinados com AND." +
                        " Como o retorno é uma lista, se não houver usuarios ele retorna uma lista vazia")
    @ApiResponse(responseCode = "200", description = "Lista de usuarios retornadas com sucesso")
    @ApiResponse(responseCode = "403", description = "Usuario não possui autorização para acessar a rota")
    public ResponseEntity<Page<UserResponseDTO>> findAllUsers(
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @ParameterObject UserFilterDTO filterDTO) {
        Page<UserResponseDTO> users = this.userService.findAllUsers(pageable, filterDTO);
        return ResponseEntity.ok(users);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Atualiza um usuario por id.",
            description = "Recebe o id do usuario e um DTO de update. " +
                        "Somente Admins e o dono da conta podem acessar. " +
                        "O e-mail nao muda por aqui (use /auth/change-email); enviar o e-mail atual e aceito.")
    @ApiResponse(responseCode = "200", description = "Usuario atualizado com sucesso")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "404", description = "Usuario não encontrado")
    @ApiResponse(responseCode = "403", description = "Usuario não possui autorização para acessar a rota")
    public ResponseEntity<UserResponseDTO> updateUser(
            @RequestBody @Valid UpdateUserDTO updateUserDTO,
            @PathVariable UUID id,
            @AuthenticationPrincipal User user) {
        UserResponseDTO updatedUser = this.userService.updateUser(id, updateUserDTO, user);
        return ResponseEntity.ok(updatedUser);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Bloqueia ou ativa um usuario",
            description = "Somente Admins. BLOCKED revoga as sessoes, invalida codigos e tokens pendentes e suspende a "
                    + "sincronizacao bancaria, com efeito imediato; ACTIVE libera um novo login. "
                    + "Nao e permitido alterar o proprio status nem o de outro ADMIN.")
    @ApiResponse(responseCode = "200", description = "Status alterado")
    @ApiResponse(responseCode = "400", description = "Status ausente ou invalido")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "403", description = "Sem permissao, proprio usuario ou alvo ADMIN")
    @ApiResponse(responseCode = "404", description = "Usuario nao encontrado ou excluido")
    public ResponseEntity<UserResponseDTO> updateStatus(@PathVariable UUID id,
                                                        @RequestBody @Valid UpdateUserStatusDTO body,
                                                        @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(this.userStatusService.updateStatus(id, body.status(), user));
    }

    @DeleteMapping("/me")
    @Operation(summary = "Solicita a exclusao da propria conta",
            description = "Exige a senha atual. A conta e bloqueada, as sessoes sao revogadas e a foto removida; os dados pessoais "
                    + "e financeiros sao apagados apos a carencia (padrao 30 dias). Fazer login durante a carencia cancela a exclusao.")
    @ApiResponse(responseCode = "204", description = "Exclusao agendada")
    @ApiResponse(responseCode = "400", description = "Senha atual incorreta ou ausente")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas de senha")
    public ResponseEntity<Void> deleteMe(@RequestBody(required = false) CurrentPasswordDTO body,
                                         @AuthenticationPrincipal User user) {
        this.accountDeletionService.requestDeletion(user.getId(), user, body == null ? null : body.currentPassword());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Solicita a exclusao de uma conta por id",
            description = "Mesmo fluxo de exclusao com carencia (soft delete + anonimizacao posterior), sem exclusao fisica. "
                    + "O dono informa a senha atual no corpo; um ADMIN pode excluir a conta de um usuario comum (nunca de outro ADMIN) "
                    + "sem informar senha e sem acesso a dados financeiros.")
    @ApiResponse(responseCode = "204", description = "Exclusao agendada")
    @ApiResponse(responseCode = "400", description = "Senha atual incorreta ou ausente (exclusao da propria conta)")
    @ApiResponse(responseCode = "404", description = "Usuario nao encontrado ou ja excluido")
    @ApiResponse(responseCode = "403", description = "Usuario nao possui autorizacao para acessar a rota")
    public ResponseEntity<Void> deleteUser(@PathVariable UUID id, @RequestBody(required = false) CurrentPasswordDTO body,
                                           @AuthenticationPrincipal User user){
        this.accountDeletionService.requestDeletion(id, user, body == null ? null : body.currentPassword());
        return ResponseEntity.noContent().build();
    }
}
