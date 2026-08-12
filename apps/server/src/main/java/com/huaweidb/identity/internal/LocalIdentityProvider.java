package com.huaweidb.identity.internal;

import com.huaweidb.contracts.v1.ContractVersions;
import com.huaweidb.contracts.v1.SubjectContext;
import com.huaweidb.identity.AuthenticatedIdentity;
import com.huaweidb.identity.AuthenticationCredential;
import com.huaweidb.identity.AuthenticationRejectedException;
import com.huaweidb.identity.IdentityProvider;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class LocalIdentityProvider implements IdentityProvider {

    private final UserRepository userRepository;
    private final OrganizationMembershipRepository membershipRepository;
    private final UserRoleRepository userRoleRepository;
    private final SubjectAttributeRepository attributeRepository;

    LocalIdentityProvider(
            UserRepository userRepository,
            OrganizationMembershipRepository membershipRepository,
            UserRoleRepository userRoleRepository,
            SubjectAttributeRepository attributeRepository) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.userRoleRepository = userRoleRepository;
        this.attributeRepository = attributeRepository;
    }

    @Override
    public AuthenticatedIdentity authenticate(AuthenticationCredential ignored) {
        throw new AuthenticationRejectedException();
    }

    @Override
    @Transactional(readOnly = true, noRollbackFor = AuthenticationRejectedException.class)
    public AuthenticatedIdentity resolveActiveIdentity(String subjectId) {
        UserEntity user =
                userRepository
                        .findById(subjectId)
                        .orElseThrow(AuthenticationRejectedException::new);
        if (!isActive(user)) {
            throw new AuthenticationRejectedException();
        }
        return resolved(user);
    }

    private AuthenticatedIdentity resolved(UserEntity user) {
        OrganizationMembershipEntity membership =
                membershipRepository
                        .findByUserId(user.userId())
                        .orElseThrow(AuthenticationRejectedException::new);
        List<String> roles =
                userRoleRepository.findByIdUserIdOrderByIdRoleCode(user.userId()).stream()
                        .map(UserRoleEntity::roleCode)
                        .toList();
        List<SubjectContext.SubjectAttribute> attributes =
                attributeRepository.findByUserIdOrderByAttributeName(user.userId()).stream()
                        .map(
                                attribute ->
                                        new SubjectContext.SubjectAttribute(
                                                attribute.attributeName(),
                                                attribute.attributeValue()))
                        .toList();
        if (roles.isEmpty()) {
            throw new AuthenticationRejectedException();
        }
        SubjectContext subject =
                new SubjectContext(
                        ContractVersions.V1,
                        user.userId(),
                        SubjectContext.SubjectType.USER,
                        membership.organizationId(),
                        roles,
                        attributes,
                        user.authorizationVersion());
        return new AuthenticatedIdentity(subject, user.tokenVersion());
    }

    private static boolean isActive(UserEntity user) {
        return "ACTIVE".equals(user.status());
    }
}
