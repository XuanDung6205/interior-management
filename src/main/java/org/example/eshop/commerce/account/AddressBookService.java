package org.example.eshop.commerce.account;

import org.example.eshop.commerce.common.CommerceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AddressBookService {
    private final JdbcAddressBookRepository addresses;
    private final AccountAuditLog audit;

    public AddressBookService(JdbcAddressBookRepository addresses, AccountAuditLog audit) {
        this.addresses = addresses;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AddressResponse> list(long userId) {
        return addresses.findByUserId(userId);
    }

    @Transactional
    public AddressResponse create(long userId, AddressRequest request) {
        lockUser(userId);
        boolean firstAddress = addresses.countByUserId(userId) == 0;
        AddressResponse created = addresses.insert(userId, request, firstAddress);
        audit.append(userId, "ADDRESS_CREATED", "ADDRESS", created.id(), java.util.Map.of(),
                java.util.Map.of("isDefault", created.isDefault()));
        return created;
    }

    @Transactional
    public AddressResponse update(long userId, long addressId, AddressRequest request) {
        lockUser(userId);
        AddressResponse before = addresses.findOwned(userId, addressId).orElseThrow(AddressBookService::addressNotFound);
        addresses.updateOwned(userId, addressId, request);
        AddressResponse after = addresses.findOwned(userId, addressId).orElseThrow(AddressBookService::addressNotFound);
        audit.append(userId, "ADDRESS_UPDATED", "ADDRESS", addressId,
                java.util.Map.of("isDefault", before.isDefault()), java.util.Map.of("isDefault", after.isDefault()));
        return after;
    }

    @Transactional
    public AddressResponse makeDefault(long userId, long addressId) {
        lockUser(userId);
        AddressResponse before = addresses.findOwned(userId, addressId).orElseThrow(AddressBookService::addressNotFound);
        addresses.clearDefaultForUser(userId);
        if (addresses.setDefaultOwned(userId, addressId) != 1) {
            throw addressNotFound();
        }
        AddressResponse after = addresses.findOwned(userId, addressId).orElseThrow(AddressBookService::addressNotFound);
        if (!before.isDefault()) audit.append(userId, "ADDRESS_DEFAULT_CHANGED", "ADDRESS", addressId,
                java.util.Map.of("isDefault", false), java.util.Map.of("isDefault", true));
        return after;
    }

    @Transactional
    public void delete(long userId, long addressId) {
        lockUser(userId);
        AddressResponse before = addresses.findOwned(userId, addressId).orElseThrow(AddressBookService::addressNotFound);
        if (addresses.deleteOwned(userId, addressId) != 1) {
            throw addressNotFound();
        }
        audit.append(userId, "ADDRESS_DELETED", "ADDRESS", addressId,
                java.util.Map.of("isDefault", before.isDefault()), java.util.Map.of());
    }

    private void lockUser(long userId) {
        if (!addresses.lockUser(userId)) {
            throw CommerceException.notFound("ACCOUNT_NOT_FOUND", "Customer account was not found.");
        }
    }

    private static CommerceException addressNotFound() {
        return CommerceException.notFound("ADDRESS_NOT_FOUND", "Address was not found.");
    }
}
