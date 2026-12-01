-- Restore warranty as an operational workflow after V017 removed the unused legacy table.
-- Existing order and payment rows are never copied into replacement fulfillment.
CREATE TABLE IF NOT EXISTS warranty_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    case_number VARCHAR(40) NOT NULL,
    order_id BIGINT NOT NULL,
    order_item_id BIGINT NOT NULL,
    requested_by BIGINT NOT NULL,
    quantity INT NOT NULL,
    issue_description VARCHAR(1000) NOT NULL,
    contact_name VARCHAR(150) NOT NULL,
    contact_phone VARCHAR(30) NOT NULL,
    service_address VARCHAR(1000),
    status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED',
    assigned_to BIGINT,
    scheduled_at DATETIME(6),
    resolution_note VARCHAR(1000),
    requested_at DATETIME(6) NOT NULL,
    resolved_at DATETIME(6),
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_warranty_number UNIQUE(case_number),
    CONSTRAINT ck_warranty_quantity CHECK(quantity>0),
    CONSTRAINT ck_warranty_status CHECK(status IN ('REQUESTED','APPROVED','REJECTED','IN_PROGRESS','COMPLETED','CANCELLED')),
    CONSTRAINT fk_warranty_item FOREIGN KEY(order_item_id,order_id) REFERENCES order_items(id,order_id),
    CONSTRAINT fk_warranty_requester FOREIGN KEY(requested_by) REFERENCES users(id),
    CONSTRAINT fk_warranty_assignee FOREIGN KEY(assigned_to) REFERENCES users(id),
    KEY idx_warranty_order(order_id,requested_at),
    KEY idx_warranty_queue(status,requested_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS return_service_tickets (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    return_item_id BIGINT NOT NULL,
    resolution VARCHAR(20) NOT NULL,
    quantity INT NOT NULL,
    variant_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    assigned_to BIGINT,
    warehouse_id BIGINT,
    carrier VARCHAR(100),
    tracking_number VARCHAR(150),
    service_note VARCHAR(1000),
    dispatched_at DATETIME(6),
    completed_at DATETIME(6),
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_return_service_item UNIQUE(return_item_id),
    CONSTRAINT ck_return_service_resolution CHECK(resolution IN ('EXCHANGE','REPAIR')),
    CONSTRAINT ck_return_service_status CHECK(status IN ('PENDING','IN_PROGRESS','DISPATCHED','COMPLETED')),
    CONSTRAINT ck_return_service_quantity CHECK(quantity>0),
    CONSTRAINT fk_return_service_item FOREIGN KEY(return_item_id) REFERENCES return_items(id),
    CONSTRAINT fk_return_service_variant FOREIGN KEY(variant_id) REFERENCES product_variants(id),
    CONSTRAINT fk_return_service_assignee FOREIGN KEY(assigned_to) REFERENCES users(id),
    CONSTRAINT fk_return_service_warehouse FOREIGN KEY(warehouse_id) REFERENCES warehouses(id),
    KEY idx_return_service_status(status,updated_at)
) ENGINE=InnoDB;

-- A balance may predate movement tracking (demo seed/import). Capture its current
-- ledger position once; later runs check every movement after that position.
CREATE TABLE IF NOT EXISTS inventory_reconciliation_baselines (
    warehouse_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    on_hand_quantity INT NOT NULL,
    last_movement_id BIGINT NOT NULL,
    captured_at DATETIME(6) NOT NULL,
    PRIMARY KEY(warehouse_id,variant_id),
    CONSTRAINT fk_reconciliation_baseline_balance FOREIGN KEY(warehouse_id,variant_id)
        REFERENCES inventory_balances(warehouse_id,variant_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS inventory_reconciliation_runs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    started_at DATETIME(6) NOT NULL,
    checked_count INT NOT NULL,
    discrepancy_count INT NOT NULL,
    triggered_by BIGINT,
    CONSTRAINT fk_reconciliation_actor FOREIGN KEY(triggered_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS inventory_reconciliation_lines (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    variant_id BIGINT NOT NULL,
    recorded_on_hand INT NOT NULL,
    expected_on_hand BIGINT NOT NULL,
    recorded_reserved INT NOT NULL,
    expected_reserved BIGINT NOT NULL,
    CONSTRAINT fk_reconciliation_line_run FOREIGN KEY(run_id) REFERENCES inventory_reconciliation_runs(id),
    CONSTRAINT fk_reconciliation_line_balance FOREIGN KEY(warehouse_id,variant_id)
        REFERENCES inventory_balances(warehouse_id,variant_id),
    KEY idx_reconciliation_lines_run(run_id)
) ENGINE=InnoDB;
