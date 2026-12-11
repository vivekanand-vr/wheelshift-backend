package com.wheelshiftpro.service.impl;

import org.springframework.util.StringUtils;
import com.wheelshiftpro.dto.response.ClientLookupResponse;
import com.wheelshiftpro.dto.response.ClientStatisticsResponse;
import com.wheelshiftpro.dto.request.ClientRequest;
import com.wheelshiftpro.dto.response.ClientResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.ClientStatus;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.DuplicateResourceException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.ClientMapper;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.ClientService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import com.wheelshiftpro.utils.ScopeSpecifications;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class ClientServiceImpl implements ClientService {

    private final ClientRepository clientRepository;
    private final ClientMapper clientMapper;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;

    @Override
    public ClientResponse createClient(ClientRequest request) {
        log.debug("Creating client: {}", request.getName());

        if (clientRepository.existsByEmail(request.getEmail())) {
            throw new DuplicateResourceException("Client", "email", request.getEmail());
        }

        Client client = clientMapper.toEntity(request);
        Client saved = clientRepository.save(client);

        auditService.log(AuditCategory.CLIENT, saved.getId(), "CREATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "Email: " + saved.getEmail());
        log.info("Created client with ID: {}", saved.getId());
        return clientMapper.toResponse(saved);
    }

    @Override
    public ClientResponse updateClient(Long id, ClientRequest request) {
        log.debug("Updating client ID: {}", id);

        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", id));
        assertClientInScope(client);

        if (request.getEmail() != null &&
                clientRepository.existsByEmailAndIdNot(request.getEmail(), id)) {
            throw new DuplicateResourceException("Client", "email", request.getEmail());
        }

        clientMapper.updateEntityFromRequest(request, client);
        Client updated = clientRepository.save(client);

        auditService.log(AuditCategory.CLIENT, id, "UPDATE",
                AuditLevel.REGULAR, resolveCurrentEmployee(), "Email: " + updated.getEmail());
        log.info("Updated client ID: {}", id);
        return clientMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public ClientResponse getClientById(Long id) {
        log.debug("Fetching client ID: {}", id);

        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", id));
        assertClientInScope(client);

        return clientMapper.toResponse(client);
    }

    @Override
    @Transactional(readOnly = true)
    public ClientResponse getClientByEmail(String email) {
        log.debug("Fetching client by email: {}", email);

        Client client = clientRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Client", "email", email));
        assertClientInScope(client);

        return clientMapper.toResponse(client);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ClientResponse> getAllClients(int page, int size) {
        log.debug("Fetching all clients - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<Client> clientsPage = page(ScopeSpecifications.all(), pageable, () -> clientRepository.findAll(pageable));

        return buildPageResponse(clientsPage);
    }

    @Override
    public void deleteClient(Long id) {
        log.debug("Deleting client ID: {}", id);

        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", id));
        assertClientInScope(client);

        boolean hasOpenInquiries = client.getInquiries().stream()
                .anyMatch(i -> i.getStatus() == InquiryStatus.OPEN
                        || i.getStatus() == InquiryStatus.IN_PROGRESS);
        if (hasOpenInquiries) {
            throw new BusinessException(
                    "Cannot delete client with open inquiries", "CLIENT_HAS_OPEN_INQUIRIES");
        }

        boolean hasActiveReservations = client.getReservations().stream()
                .anyMatch(r -> r.getStatus() == ReservationStatus.PENDING
                        || r.getStatus() == ReservationStatus.CONFIRMED);
        if (hasActiveReservations) {
            throw new BusinessException(
                    "Cannot delete client with active reservations", "CLIENT_HAS_ACTIVE_RESERVATIONS");
        }

        clientRepository.delete(client);
        auditService.log(AuditCategory.CLIENT, id, "DELETE",
                AuditLevel.HIGH, resolveCurrentEmployee(), "Email: " + client.getEmail());
        log.info("Deleted client ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ClientResponse> searchClients(String searchTerm, int page, int size) {
        log.debug("Searching clients with term: {}", searchTerm);

        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<Client> clientsPage = page(matches(searchTerm), pageable, () -> clientRepository.searchClients(searchTerm, pageable));

        return buildPageResponse(clientsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ClientResponse> getClientsByStatus(ClientStatus status, int page, int size) {
        log.debug("Fetching clients by status: {}", status);

        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Page<Client> clientsPage = page(statusIs(status), pageable, () -> clientRepository.findByStatus(status, pageable));

        return buildPageResponse(clientsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClientResponse> getTopBuyers(int limit) {
        log.debug("Fetching top {} buyers", limit);

        Pageable pageable = PageRequest.of(0, limit);
        List<Client> topBuyers = dataScopeFilter.restriction()
                .map(scope -> clientRepository.findAll(
                        ((Specification<Client>) (r, q, cb) -> cb.greaterThan(r.get("totalPurchases"), 0))
                                .and(ScopeSpecifications.clients(scope)),
                        PageRequest.of(0, limit, Sort.by("totalPurchases").descending())).getContent())
                .orElseGet(() -> clientRepository.findTopBuyers(pageable));

        return clientMapper.toResponseList(topBuyers);
    }

    @Override
    public void incrementPurchaseCount(Long clientId) {
        incrementPurchaseCount(clientId, LocalDate.now());
    }

    @Override
    public void incrementPurchaseCount(Long clientId, LocalDate purchaseDate) {
        log.debug("Incrementing purchase count for client ID: {}", clientId);

        Client client = clientRepository.findById(clientId)
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", clientId));

        client.setTotalPurchases(client.getTotalPurchases() + 1);
        LocalDate date = purchaseDate != null ? purchaseDate : LocalDate.now();
        if (client.getLastPurchase() == null || date.isAfter(client.getLastPurchase())) {
            client.setLastPurchase(date);
        }
        clientRepository.save(client);

        log.info("Incremented purchase count for client ID: {}", clientId);
    }

    @Override
    @Transactional(readOnly = true)
    public ClientStatisticsResponse getClientStatistics() {
        log.debug("Calculating overall client statistics");

        Optional<ScopeContext> scope = dataScopeFilter.restriction();
        long totalClients = scope
                .map(s -> clientRepository.count(ScopeSpecifications.<Client>clients(s)))
                .orElseGet(clientRepository::count);
        long activeClients = scope
                .map(s -> clientRepository.count(statusIs(ClientStatus.ACTIVE).and(ScopeSpecifications.clients(s))))
                .orElseGet(() -> clientRepository.findByStatus(ClientStatus.ACTIVE, Pageable.unpaged()).getTotalElements());

        return ClientStatisticsResponse.builder()
                .totalClients(totalClients)
                .activeClients(activeClients)
                .inactiveClients(totalClients - activeClients)
                .build();
    }

    @Override
    public ClientResponse updateClientStatus(Long id, ClientStatus status) {
        log.debug("Updating client ID: {} status to: {}", id, status);

        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Client", "id", id));
        assertClientInScope(client);

        ClientStatus previous = client.getStatus();
        client.setStatus(status);
        Client updated = clientRepository.save(client);

        auditService.log(AuditCategory.CLIENT, id, "STATUS_CHANGE",
                AuditLevel.HIGH, resolveCurrentEmployee(),
                "From " + previous + " to " + status);
        log.info("Updated client ID: {} status from {} to {}", id, previous, status);
        return clientMapper.toResponse(updated);
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ClientLookupResponse> lookupClients(String query, ClientStatus status, int page, int size) {
        String q = StringUtils.hasText(query) ? query.trim() : null;
        Pageable pageable = PageRequests.of(page, size, Sort.by("name"));
        Specification<Client> criteria = (q == null ? ScopeSpecifications.<Client>all() : matches(q))
                .and(status == null ? ScopeSpecifications.all() : statusIs(status));
        Page<Client> result = page(criteria, pageable, () -> clientRepository.lookup(q, status, pageable));

        List<ClientLookupResponse> content = result.getContent().stream()
                .map(c -> ClientLookupResponse.builder()
                        .id(c.getId())
                        .name(c.getName())
                        .email(c.getEmail())
                        .phone(c.getPhone())
                        .status(c.getStatus())
                        .build())
                .toList();

        return PageResponse.<ClientLookupResponse>builder()
                .content(content)
                .pageNumber(result.getNumber())
                .pageSize(result.getSize())
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .first(result.isFirst())
                .last(result.isLast())
                .build();
    }

    private PageResponse<ClientResponse> buildPageResponse(Page<Client> page) {
        List<ClientResponse> content = clientMapper.toResponseList(page.getContent());

        return PageResponse.<ClientResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }
    // ---- data scope ----

    /**
     * Clients have no location (a client can buy at any branch). Under ASSIGNMENT / DEPARTMENT scope an
     * employee sees their clients: those with an inquiry or sale owned within the scope, plus clients
     * with no inquiry or sale yet.
     */
    private void assertClientInScope(Client client) {
        dataScopeFilter.check(scope -> clientRepository.exists(
                ((Specification<Client>) (r, q, cb) -> cb.equal(r.get("id"), client.getId()))
                        .and(ScopeSpecifications.clients(scope))),
                ResourceType.CLIENT, client.getId());
    }

    private Page<Client> page(Specification<Client> criteria, Pageable pageable, Supplier<Page<Client>> unrestricted) {
        return dataScopeFilter.restriction()
                .map(scope -> clientRepository.findAll(criteria.and(ScopeSpecifications.clients(scope)), pageable))
                .orElseGet(unrestricted);
    }

    private static Specification<Client> statusIs(ClientStatus status) {
        return (r, q, cb) -> cb.equal(r.get("status"), status);
    }

    /** Same matching as {@code ClientRepository.searchClients}: name, email or phone contains the term. */
    private static Specification<Client> matches(String term) {
        return (r, q, cb) -> {
            String like = "%" + term.toLowerCase() + "%";
            return cb.or(
                    cb.like(cb.lower(r.get("name")), like),
                    cb.like(cb.lower(r.get("email")), like),
                    cb.like(r.get("phone"), "%" + term + "%"));
        };
    }
}
