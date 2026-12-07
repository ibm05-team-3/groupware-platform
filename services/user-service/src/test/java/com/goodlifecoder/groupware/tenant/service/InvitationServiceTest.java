package com.goodlifecoder.groupware.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.goodlifecoder.groupware.common.config.AppProperties;
import com.goodlifecoder.groupware.common.config.MailProperties;
import com.goodlifecoder.groupware.security.dao.RefreshTokenDAO;
import com.goodlifecoder.groupware.security.mail.InvitationMailSender;
import com.goodlifecoder.groupware.tenant.dto.InvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.PendingInvitationResponse;
import com.goodlifecoder.groupware.tenant.dto.TenantResponse;
import com.goodlifecoder.groupware.tenant.entity.InvitationEntity;
import com.goodlifecoder.groupware.tenant.entity.MembershipStatus;
import com.goodlifecoder.groupware.tenant.entity.TenantEntity;
import com.goodlifecoder.groupware.tenant.entity.TenantStatus;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipEntity;
import com.goodlifecoder.groupware.tenant.entity.UserTenantMembershipId;
import com.goodlifecoder.groupware.tenant.repository.InvitationRepository;
import com.goodlifecoder.groupware.tenant.repository.UserTenantMembershipRepository;
import com.goodlifecoder.groupware.tenant.service.InvitationService.AlreadyMemberException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InactiveTenantException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvalidInvitationTokenException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationMailException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationNotFoundException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvalidInvitationException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.MailDisabledException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.MissingAccountException;
import com.goodlifecoder.groupware.tenant.service.InvitationService.InvitationForbiddenException;
import com.goodlifecoder.groupware.tenant.service.InvitedEmployeeService.EmployeeLinkException;
import com.goodlifecoder.groupware.user.entity.UserEntity;
import com.goodlifecoder.groupware.user.repository.UserRepository;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class InvitationServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID INVITE_ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID ACCEPTOR_ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final String LINK_PREFIX = "http://localhost:5173/invitations/accept?token=";
    private static final String RAW_TOKEN = "raw-token";
    private static final List<String> PERMISSIONS = List.of(InvitationService.CREATE_PERMISSION);

    private final UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
    private final UserTenantMembershipRepository memberships =
            org.mockito.Mockito.mock(UserTenantMembershipRepository.class);
    private final InvitationRepository invitations = org.mockito.Mockito.mock(InvitationRepository.class);
    private final InvitationMailSender mail = org.mockito.Mockito.mock(InvitationMailSender.class);
    private final InvitationTokens tokens = org.mockito.Mockito.mock(InvitationTokens.class);
    private final InvitedEmployeeService invitedEmployees = org.mockito.Mockito.mock(InvitedEmployeeService.class);

    @BeforeEach
    void noExistingInvite() {
        lenient().when(invitations.findByTenant_IdAndEmail(any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void rootStoresTheHashAndEmailsOnlyTheAcceptLink() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(invitations.saveAndFlush(any())).thenAnswer(invocation -> withId(invocation.getArgument(0)));
        InvitationService service = service(true);

        InvitationResponse created = service.invite(USER_ID, TENANT_ID, PERMISSIONS, " Person@Example.com ", 15L);

        assertThat(created).isEqualTo(new InvitationResponse(INVITE_ID, "person@example.com", 15L));
        ArgumentCaptor<InvitationEntity> stored = ArgumentCaptor.forClass(InvitationEntity.class);
        verify(invitations).saveAndFlush(stored.capture());
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(mail).send(org.mockito.ArgumentMatchers.eq("person@example.com"), url.capture());
        assertThat(url.getValue()).startsWith(LINK_PREFIX);
        String rawToken = URLDecoder.decode(url.getValue().substring(LINK_PREFIX.length()), StandardCharsets.UTF_8);
        assertThat(stored.getValue().getTokenHash()).isEqualTo(RefreshTokenDAO.hash(rawToken));
        assertThat(stored.getValue().getTokenHash()).isNotEqualTo(rawToken);
        assertThat(stored.getValue().getEmployeeId()).isEqualTo(15L);
        assertThat(stored.getValue().getTenant().getId()).isEqualTo(TENANT_ID);
    }

    @Test
    void employeeCanBeOmitted() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(invitations.saveAndFlush(any())).thenAnswer(invocation -> withId(invocation.getArgument(0)));

        InvitationResponse created = service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null);

        assertThat(created.employeeId()).isNull();
        ArgumentCaptor<InvitationEntity> stored = ArgumentCaptor.forClass(InvitationEntity.class);
        verify(invitations).saveAndFlush(stored.capture());
        assertThat(stored.getValue().getEmployeeId()).isNull();
    }

    @Test
    void memberWithThePermissionCanInviteWithoutBeingRoot() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.ACTIVE, TenantStatus.ACTIVE)));
        when(invitations.saveAndFlush(any())).thenAnswer(invocation -> withId(invocation.getArgument(0)));

        InvitationResponse created = service(true).invite(
                USER_ID, TENANT_ID, List.of("user:*"), "person@example.com", null);

        assertThat(created.email()).isEqualTo("person@example.com");
    }

    @Test
    void rejectsACallerWithoutThePermission() {
        assertThatThrownBy(() -> service(true).invite(
                USER_ID, TENANT_ID, List.of("hr:*"), "person@example.com", null))
                .isInstanceOf(InvitationForbiddenException.class);

        verify(memberships, never()).findByIdUserIdAndIdTenantId(any(), any());
        verify(invitations, never()).saveAndFlush(any());
        verify(mail, never()).send(any(), any());
    }

    @Test
    void rejectsASuspendedMember() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(true, MembershipStatus.SUSPENDED, TenantStatus.ACTIVE)));

        assertThatThrownBy(() -> service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .isInstanceOf(InvitationForbiddenException.class);

        verify(invitations, never()).saveAndFlush(any());
    }

    @Test
    void rejectsASuspendedTenant() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(true, MembershipStatus.ACTIVE, TenantStatus.SUSPENDED)));

        assertThatThrownBy(() -> service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .isInstanceOf(InvitationForbiddenException.class);

        verify(invitations, never()).saveAndFlush(any());
    }

    @Test
    void rejectsASessionThatHasNotEnteredATenant() {
        assertThatThrownBy(() -> service(true).invite(USER_ID, null, PERMISSIONS, "person@example.com", null))
                .isInstanceOf(InvitationForbiddenException.class);

        verify(memberships, never()).findByIdUserIdAndIdTenantId(any(), any());
        verify(invitations, never()).saveAndFlush(any());
    }

    @Test
    void rejectsAMalformedEmail() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "not-an-email", null))
                .isInstanceOf(InvalidInvitationException.class);

        verify(invitations, never()).saveAndFlush(any());
        verify(mail, never()).send(any(), any());
    }

    @Test
    void rejectsANonPositiveEmployeeId() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", 0L))
                .isInstanceOf(InvalidInvitationException.class);

        verify(invitations, never()).saveAndFlush(any());
    }

    @Test
    void doesNotStoreAnInviteWhenMailIsOff() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(false).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .isInstanceOf(MailDisabledException.class);

        verify(invitations, never()).saveAndFlush(any());
        verify(mail, never()).send(any(), any());
    }

    @Test
    void removesTheInviteWhenTheMailFails() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(invitations.saveAndFlush(any())).thenAnswer(invocation -> withId(invocation.getArgument(0)));
        org.mockito.Mockito.doThrow(new IllegalStateException("smtp"))
                .when(mail).send(any(), any());

        assertThatThrownBy(() -> service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", null))
                .isInstanceOf(InvitationMailException.class);

        ArgumentCaptor<InvitationEntity> removed = ArgumentCaptor.forClass(InvitationEntity.class);
        verify(invitations).delete(removed.capture());
        assertThat(removed.getValue().getId()).isEqualTo(INVITE_ID);
    }

    @Test
    void acceptAttachesTheSignedInAccountAndDropsTheInvite() {
        InvitationEntity invitation = pendingInvite("other@example.com", 15L);
        when(tokens.findUsable(RAW_TOKEN)).thenReturn(Optional.of(invitation));
        when(users.findById(ACCEPTOR_ID)).thenReturn(Optional.of(account(" Other@Example.com ")));
        when(memberships.findByIdUserIdAndIdTenantId(ACCEPTOR_ID, TENANT_ID)).thenReturn(Optional.empty());

        TenantResponse joined = service(true).accept(ACCEPTOR_ID, " " + RAW_TOKEN + " ");

        assertThat(joined).isEqualTo(new TenantResponse("아크미", "acme"));
        ArgumentCaptor<UserTenantMembershipEntity> stored = ArgumentCaptor.forClass(UserTenantMembershipEntity.class);
        verify(memberships).saveAndFlush(stored.capture());
        assertThat(stored.getValue().isRoot()).isFalse();
        assertThat(stored.getValue().getStatus()).isEqualTo(MembershipStatus.ACTIVE);
        assertThat(stored.getValue().getId()).isEqualTo(new UserTenantMembershipId(ACCEPTOR_ID, TENANT_ID));
        verify(users, never()).findByEmail(any());
        verify(invitedEmployees).linkAcceptedAccount(TENANT_ID, 15L, ACCEPTOR_ID);
        verify(invitations).delete(invitation);
        verify(invitations).clearEmployeeId(TENANT_ID, 15L);
        verify(mail, never()).send(any(), any());
    }

    @Test
    void acceptKeepsTheInviteWhenTheEmployeeLinkFails() {
        InvitationEntity invitation = pendingInvite("person@example.com", 15L);
        when(tokens.findUsable(RAW_TOKEN)).thenReturn(Optional.of(invitation));
        when(users.findById(ACCEPTOR_ID)).thenReturn(Optional.of(account("person@example.com")));
        when(memberships.findByIdUserIdAndIdTenantId(ACCEPTOR_ID, TENANT_ID)).thenReturn(Optional.empty());
        org.mockito.Mockito.doThrow(new EmployeeLinkException(InvitedEmployeeService.HR_UNAVAILABLE))
                .when(invitedEmployees).linkAcceptedAccount(TENANT_ID, 15L, ACCEPTOR_ID);

        assertThatThrownBy(() -> service(true).accept(ACCEPTOR_ID, RAW_TOKEN))
                .isInstanceOf(EmployeeLinkException.class);

        verify(memberships, never()).saveAndFlush(any());
        verify(invitations, never()).delete(any());
        verify(invitations, never()).clearEmployeeId(any(), any());
    }

    @Test
    void acceptRejectsAnUnknownToken() {
        when(tokens.findUsable(RAW_TOKEN)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service(true).accept(ACCEPTOR_ID, RAW_TOKEN))
                .isInstanceOf(InvalidInvitationTokenException.class);

        verify(memberships, never()).saveAndFlush(any());
        verify(invitations, never()).delete(any());
    }

    @Test
    void acceptRejectsABlankToken() {
        assertThatThrownBy(() -> service(true).accept(ACCEPTOR_ID, " "))
                .isInstanceOf(InvalidInvitationException.class);

        verify(tokens, never()).findUsable(any());
    }

    @Test
    void acceptLeavesTheInviteWhenTheAccountIsAlreadyAMember() {
        when(tokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(pendingInvite("other@example.com", null)));
        when(users.findById(ACCEPTOR_ID)).thenReturn(Optional.of(account("other@example.com")));
        when(memberships.findByIdUserIdAndIdTenantId(ACCEPTOR_ID, TENANT_ID))
                .thenReturn(Optional.of(membership(false, MembershipStatus.ACTIVE, TenantStatus.ACTIVE)));

        assertThatThrownBy(() -> service(true).accept(ACCEPTOR_ID, RAW_TOKEN))
                .isInstanceOf(AlreadyMemberException.class);

        verify(memberships, never()).saveAndFlush(any());
        verify(invitations, never()).delete(any());
    }

    @Test
    void acceptLeavesTheInviteWhenTheTenantIsSuspended() {
        InvitationEntity invitation = InvitationEntity.builder()
                .id(INVITE_ID)
                .tenant(TenantEntity.builder().id(TENANT_ID).name("아크미").slug("acme").status(TenantStatus.SUSPENDED).build())
                .email("other@example.com")
                .tokenHash(RefreshTokenDAO.hash(RAW_TOKEN))
                .build();
        when(tokens.findUsable(RAW_TOKEN)).thenReturn(Optional.of(invitation));

        assertThatThrownBy(() -> service(true).accept(ACCEPTOR_ID, RAW_TOKEN))
                .isInstanceOf(InactiveTenantException.class);

        verify(users, never()).findById(any());
        verify(invitations, never()).delete(any());
    }

    @Test
    void acceptAttachesWhenTheAccountEmailDiffers() {
        InvitationEntity invitation = pendingInvite("person@example.com", 15L);
        when(tokens.findUsable(RAW_TOKEN)).thenReturn(Optional.of(invitation));
        when(users.findById(ACCEPTOR_ID)).thenReturn(Optional.of(account(" Other@Example.com ")));
        when(memberships.findByIdUserIdAndIdTenantId(ACCEPTOR_ID, TENANT_ID)).thenReturn(Optional.empty());

        TenantResponse joined = service(true).accept(ACCEPTOR_ID, RAW_TOKEN);

        assertThat(joined).isEqualTo(new TenantResponse("아크미", "acme"));
        verify(invitedEmployees).linkAcceptedAccount(TENANT_ID, 15L, ACCEPTOR_ID);
        verify(memberships).saveAndFlush(any());
        verify(invitations).delete(invitation);
        verify(invitations).clearEmployeeId(TENANT_ID, 15L);
    }

    @Test
    void acceptAttachesWhenTheAccountHasNoEmail() {
        InvitationEntity invitation = pendingInvite("person@example.com", null);
        when(tokens.findUsable(RAW_TOKEN)).thenReturn(Optional.of(invitation));
        when(users.findById(ACCEPTOR_ID)).thenReturn(Optional.of(account(null)));
        when(memberships.findByIdUserIdAndIdTenantId(ACCEPTOR_ID, TENANT_ID)).thenReturn(Optional.empty());

        TenantResponse joined = service(true).accept(ACCEPTOR_ID, RAW_TOKEN);

        assertThat(joined).isEqualTo(new TenantResponse("아크미", "acme"));
        verify(invitedEmployees, never()).linkAcceptedAccount(any(), anyLong(), any());
        verify(memberships).saveAndFlush(any());
        verify(invitations).delete(invitation);
        verify(invitations, never()).clearEmployeeId(any(), any());
    }

    @Test
    void acceptRejectsAMissingAccount() {
        when(tokens.findUsable(RAW_TOKEN))
                .thenReturn(Optional.of(pendingInvite("other@example.com", null)));
        when(users.findById(ACCEPTOR_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service(true).accept(ACCEPTOR_ID, RAW_TOKEN))
                .isInstanceOf(MissingAccountException.class);

        verify(memberships, never()).saveAndFlush(any());
        verify(invitations, never()).delete(any());
    }

    @Test
    void sameEmailReplacesTheLink() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        InvitationEntity existing = pendingInvite("person@example.com", 15L);
        existing.replaceLink(15L, "old-hash");
        when(invitations.findByTenant_IdAndEmail(TENANT_ID, "person@example.com")).thenReturn(Optional.of(existing));

        InvitationResponse updated = service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", 22L);

        assertThat(updated.employeeId()).isEqualTo(22L);
        assertThat(existing.getEmployeeId()).isEqualTo(22L);
        assertThat(existing.getTokenHash()).isNotEqualTo("old-hash");
        verify(invitations, never()).saveAndFlush(any());
        verify(mail).send(org.mockito.ArgumentMatchers.eq("person@example.com"), any());
    }

    @Test
    void keepsThePreviousLinkWhenReplacementMailFails() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        InvitationEntity existing = pendingInvite("person@example.com", 15L);
        existing.replaceLink(15L, "old-hash");
        when(invitations.findByTenant_IdAndEmail(TENANT_ID, "person@example.com")).thenReturn(Optional.of(existing));
        org.mockito.Mockito.doThrow(new IllegalStateException("smtp")).when(mail).send(any(), any());

        assertThatThrownBy(() -> service(true).invite(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com", 22L))
                .isInstanceOf(InvitationMailException.class);

        assertThat(existing.getEmployeeId()).isEqualTo(15L);
        assertThat(existing.getTokenHash()).isEqualTo("old-hash");
        verify(invitations, never()).delete(any());
    }

    @Test
    void listReturnsPendingInvitesForTheTenant() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(invitations.findByTenant_IdOrderByEmailAsc(TENANT_ID)).thenReturn(List.of(
                pendingInvite("assigned@example.com", 15L),
                pendingInvite("open@example.com", null)));

        List<PendingInvitationResponse> response = service(true).list(
                USER_ID, TENANT_ID, List.of(InvitationService.LIST_PERMISSION));

        assertThat(response).containsExactly(
                new PendingInvitationResponse("assigned@example.com", 15L),
                new PendingInvitationResponse("open@example.com", null));
    }

    @Test
    void listIsEmptyWhenTheTenantHasNoInvites() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        when(invitations.findByTenant_IdOrderByEmailAsc(TENANT_ID)).thenReturn(List.of());

        assertThat(service(true).list(USER_ID, TENANT_ID, List.of("user:*"))).isEmpty();
    }

    @Test
    void listRejectsCreatePermissionAlone() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(true).list(USER_ID, TENANT_ID, PERMISSIONS))
                .isInstanceOf(InvitationForbiddenException.class);
        verify(invitations, never()).findByTenant_IdOrderByEmailAsc(any());
    }

    @Test
    void cancelDeletesThePendingInviteForThatEmail() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        InvitationEntity pending = pendingInvite("person@example.com", 15L);
        when(invitations.findByTenant_IdAndEmail(TENANT_ID, "person@example.com")).thenReturn(Optional.of(pending));
        InvitationService service = service(true);

        service.cancel(USER_ID, TENANT_ID, List.of(InvitationService.DELETE_PERMISSION), " Person@Example.com ");

        verify(invitations).delete(pending);
        verify(mail, never()).send(any(), any());
    }

    @Test
    void cancelAcceptsTheServiceWildcard() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));
        InvitationEntity pending = pendingInvite("person@example.com", null);
        when(invitations.findByTenant_IdAndEmail(TENANT_ID, "person@example.com")).thenReturn(Optional.of(pending));

        service(true).cancel(USER_ID, TENANT_ID, List.of("user:*"), "person@example.com");

        verify(invitations).delete(pending);
    }

    @Test
    void cancelRejectsCreatePermissionAlone() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(true).cancel(USER_ID, TENANT_ID, PERMISSIONS, "person@example.com"))
                .isInstanceOf(InvitationForbiddenException.class);
        verify(invitations, never()).delete(any());
    }

    @Test
    void cancelRejectsAMissingInvite() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(true).cancel(
                USER_ID, TENANT_ID, List.of(InvitationService.DELETE_PERMISSION), "person@example.com"))
                .isInstanceOf(InvitationNotFoundException.class);
    }

    @Test
    void cancelRejectsABadEmail() {
        when(memberships.findByIdUserIdAndIdTenantId(USER_ID, TENANT_ID)).thenReturn(Optional.of(root()));

        assertThatThrownBy(() -> service(true).cancel(
                USER_ID, TENANT_ID, List.of(InvitationService.DELETE_PERMISSION), "nope"))
                .isInstanceOf(InvalidInvitationException.class);
        verify(invitations, never()).delete(any());
    }

    private InvitationService service(boolean mailEnabled) {
        MailProperties properties = new MailProperties(
                mailEnabled, "roomlink@gmail.com", "Groupware", Duration.ofMinutes(30));
        AppProperties appProperties = new AppProperties(
                new AppProperties.TenantWeb("http://localhost:5173/"), null);
        return new InvitationService(
                properties, users, memberships, invitations, mail, tokens, appProperties, invitedEmployees);
    }

    private static UserEntity account(String email) {
        return UserEntity.builder().id(ACCEPTOR_ID).email(email).build();
    }

    private static InvitationEntity pendingInvite(String email, Long employeeId) {
        return InvitationEntity.builder()
                .id(INVITE_ID)
                .tenant(TenantEntity.builder().id(TENANT_ID).name("아크미").slug("acme").status(TenantStatus.ACTIVE).build())
                .email(email)
                .employeeId(employeeId)
                .tokenHash(RefreshTokenDAO.hash(RAW_TOKEN))
                .build();
    }

    private static UserTenantMembershipEntity root() {
        return membership(true, MembershipStatus.ACTIVE, TenantStatus.ACTIVE);
    }

    private static UserTenantMembershipEntity membership(
            boolean root, MembershipStatus membershipStatus, TenantStatus tenantStatus) {
        TenantEntity tenant = TenantEntity.builder()
                .id(TENANT_ID)
                .name("아크미")
                .slug("acme")
                .status(tenantStatus)
                .build();
        return UserTenantMembershipEntity.builder()
                .id(new UserTenantMembershipId(USER_ID, TENANT_ID))
                .tenant(tenant)
                .root(root)
                .status(membershipStatus)
                .build();
    }

    private static InvitationEntity withId(InvitationEntity draft) {
        return InvitationEntity.builder()
                .id(INVITE_ID)
                .tenant(draft.getTenant())
                .email(draft.getEmail())
                .employeeId(draft.getEmployeeId())
                .tokenHash(draft.getTokenHash())
                .build();
    }
}
