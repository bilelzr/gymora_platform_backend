-- One row per gym: when the cash is closed, the till float, and what receipts show.
-- A gym without a row uses the defaults (closing every day, no float, ticket receipts).
create table finance_settings (
    id                uuid         primary key,
    tenant_id         uuid         not null check (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    closing_frequency varchar(10)  not null check (closing_frequency in ('DAILY', 'WEEKLY', 'MONTHLY')),
    -- ISO day of week (1 = Monday … 7 = Sunday), for weekly closings.
    closing_weekday   integer      not null check (closing_weekday between 1 and 7),
    float_millimes    bigint       not null check (float_millimes >= 0),
    receipt_name      varchar(150),
    receipt_address   varchar(300),
    receipt_phone     varchar(30),
    receipt_tax_id    varchar(40),
    receipt_footer    varchar(200),
    receipt_format    varchar(10)  not null check (receipt_format in ('TICKET', 'A4')),
    version           bigint       not null,
    created_at        timestamptz  not null,
    created_by        varchar(64),
    updated_at        timestamptz  not null,
    updated_by        varchar(64)
);
create unique index finance_settings_tenant_uq on finance_settings (tenant_id);

-- A cash closing covers every movement after the previous closing up to closed_at: payments
-- received (+) and payments voided (−). Closings are never changed.
create table finance_cash_closing (
    id                  uuid         primary key,
    tenant_id           uuid         not null check (tenant_id <> '00000000-0000-0000-0000-000000000000'),
    -- closed_at of the previous closing; null for the gym's first closing.
    period_start        timestamptz,
    closed_at           timestamptz  not null,
    float_millimes      bigint       not null,
    cash_in_millimes    bigint       not null,
    voids_millimes      bigint       not null,
    expected_millimes   bigint       not null,
    counted_millimes    bigint       not null check (counted_millimes >= 0),
    difference_millimes bigint       not null,
    payment_count       integer      not null,
    void_count          integer      not null,
    note                varchar(500),
    closed_by_name      varchar(150) not null,
    version             bigint       not null,
    created_at          timestamptz  not null,
    created_by          varchar(64),
    updated_at          timestamptz  not null,
    updated_by          varchar(64),
    check (expected_millimes = float_millimes + cash_in_millimes - voids_millimes),
    check (difference_millimes = counted_millimes - expected_millimes)
);
create unique index finance_cash_closing_at_uq on finance_cash_closing (tenant_id, closed_at);
