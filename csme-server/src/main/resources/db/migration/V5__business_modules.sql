-- =====================================================================================
-- CSME ERP — V5 : ventes, achats, paiements, caisse, banque, comptabilité, finances,
-- ressources humaines, patrimoine, CRM / marketing et tâches.
-- Toutes les tables sont isolées par entreprise (Row Level Security, cf. csme_protect).
-- =====================================================================================

-- -------------------------------------------------------------------------------------
-- Moyens de paiement (configurables par entreprise)
-- -------------------------------------------------------------------------------------
create table payment_methods
(
    id         uuid primary key,
    company_id uuid        not null references companies (id),
    name       varchar(80) not null,
    kind       varchar(16) not null,
    active     boolean     not null default true,
    created_at timestamptz not null default now(),
    constraint uq_payment_methods_name unique (company_id, name),
    constraint ck_payment_methods_kind check (kind in ('CASH', 'MOBILE_MONEY', 'BANK_TRANSFER', 'CARD', 'CHEQUE', 'OTHER'))
);
select csme_protect('payment_methods');

-- -------------------------------------------------------------------------------------
-- Banque
-- -------------------------------------------------------------------------------------
create table bank_accounts
(
    id              uuid primary key,
    company_id      uuid           not null references companies (id),
    name            varchar(120)   not null,
    bank            varchar(120),
    account_number  varchar(64),
    opening_balance numeric(18, 2) not null default 0,
    active          boolean        not null default true,
    created_at      timestamptz    not null default now(),
    constraint uq_bank_accounts_name unique (company_id, name)
);
select csme_protect('bank_accounts');

create table bank_transactions
(
    id           uuid primary key,
    company_id   uuid           not null references companies (id),
    account_id   uuid           not null references bank_accounts (id),
    occurred_on  date           not null,
    label        varchar(255)   not null,
    amount       numeric(18, 2) not null,
    reference    varchar(64),
    reconciled   boolean        not null default false,
    reconciled_at timestamptz,
    payment_id   uuid,
    created_at   timestamptz    not null default now()
);
create index ix_bank_transactions_account on bank_transactions (company_id, account_id, occurred_on desc);
select csme_protect('bank_transactions');

-- -------------------------------------------------------------------------------------
-- Caisse
-- -------------------------------------------------------------------------------------
create table cash_registers
(
    id         uuid primary key,
    company_id uuid         not null references companies (id),
    agency_id  uuid         not null references agencies (id),
    name       varchar(120) not null,
    active     boolean      not null default true,
    created_at timestamptz  not null default now(),
    constraint uq_cash_registers_name unique (company_id, name)
);
select csme_protect('cash_registers');

create table cash_sessions
(
    id             uuid primary key,
    company_id     uuid           not null references companies (id),
    register_id    uuid           not null references cash_registers (id),
    status         varchar(8)     not null default 'OPEN',
    opened_at      timestamptz    not null default now(),
    opened_by      varchar(254)   not null,
    opening_float  numeric(18, 2) not null,
    closed_at      timestamptz,
    closed_by      varchar(254),
    expected_cash  numeric(18, 2),
    counted_cash   numeric(18, 2),
    difference     numeric(18, 2),
    closing_note   varchar(500),
    constraint ck_cash_sessions_status check (status in ('OPEN', 'CLOSED')),
    constraint ck_cash_sessions_float check (opening_float >= 0)
);
-- Une seule session ouverte par caisse.
create unique index uq_cash_sessions_open on cash_sessions (register_id) where status = 'OPEN';
select csme_protect('cash_sessions');

create table cash_operations
(
    id          uuid primary key,
    company_id  uuid           not null references companies (id),
    session_id  uuid           not null references cash_sessions (id),
    kind        varchar(20)    not null,
    amount      numeric(18, 2) not null,
    method_id   uuid           not null references payment_methods (id),
    label       varchar(255)   not null,
    reference   varchar(64),
    payment_id  uuid,
    user_email  varchar(254),
    occurred_at timestamptz    not null default now(),
    constraint ck_cash_operations_kind check (kind in ('SALE_RECEIPT', 'PURCHASE_PAYMENT', 'REFUND', 'RECEIPT',
                                                       'DISBURSEMENT', 'WITHDRAWAL', 'DEPOSIT', 'EXPENSE', 'SALARY')),
    constraint ck_cash_operations_amount check (amount <> 0)
);
create index ix_cash_operations_session on cash_operations (session_id, occurred_at);
select csme_protect('cash_operations');
revoke update, delete on cash_operations from ${app_role};

-- -------------------------------------------------------------------------------------
-- Documents commerciaux (ventes et achats)
-- SALE     : QUOTE (devis), ORDER (commande), INVOICE (facture), CREDIT_NOTE (avoir / retour)
-- PURCHASE : REQUEST (demande d'achat), ORDER (bon de commande), RECEIPT (réception),
--            INVOICE (facture fournisseur), RETURN (retour fournisseur)
-- -------------------------------------------------------------------------------------
create table trade_documents
(
    id             uuid primary key,
    company_id     uuid           not null references companies (id),
    side           varchar(8)     not null,
    kind           varchar(12)    not null,
    number         varchar(32),
    status         varchar(12)    not null default 'DRAFT',
    customer_id    uuid references customers (id),
    supplier_id    uuid references suppliers (id),
    warehouse_id   uuid references warehouses (id),
    salesperson_id uuid references users (id),
    source_id      uuid references trade_documents (id),
    issue_date     date           not null default current_date,
    due_date       date,
    discount_rate  numeric(5, 2)  not null default 0,
    subtotal       numeric(18, 2) not null default 0,
    discount_total numeric(18, 2) not null default 0,
    tax_total      numeric(18, 2) not null default 0,
    total          numeric(18, 2) not null default 0,
    paid           numeric(18, 2) not null default 0,
    credited       numeric(18, 2) not null default 0,
    notes          varchar(1000),
    cancel_reason  varchar(500),
    restock        boolean,
    created_by     varchar(254),
    validated_at   timestamptz,
    validated_by   varchar(254),
    created_at     timestamptz    not null default now(),
    updated_at     timestamptz    not null default now(),
    version        bigint         not null default 0,
    constraint ck_trade_side check (side in ('SALE', 'PURCHASE')),
    constraint ck_trade_kind check ((side = 'SALE' and kind in ('QUOTE', 'ORDER', 'INVOICE', 'CREDIT_NOTE'))
        or (side = 'PURCHASE' and kind in ('REQUEST', 'ORDER', 'RECEIPT', 'INVOICE', 'RETURN'))),
    constraint ck_trade_status check (status in ('DRAFT', 'VALIDATED', 'PARTIAL', 'PAID', 'CONVERTED', 'RECEIVED',
                                                 'CANCELLED')),
    constraint ck_trade_partner check ((side = 'SALE' and supplier_id is null) or (side = 'PURCHASE' and customer_id is null)),
    constraint ck_trade_discount check (discount_rate >= 0 and discount_rate <= 100),
    constraint uq_trade_number unique (company_id, side, kind, number)
);
create index ix_trade_documents_list on trade_documents (company_id, side, kind, issue_date desc);
create index ix_trade_documents_customer on trade_documents (customer_id) where customer_id is not null;
create index ix_trade_documents_supplier on trade_documents (supplier_id) where supplier_id is not null;
create index ix_trade_documents_source on trade_documents (source_id) where source_id is not null;
select csme_protect('trade_documents');

create table trade_lines
(
    id             uuid primary key,
    company_id     uuid           not null references companies (id),
    document_id    uuid           not null references trade_documents (id) on delete cascade,
    line_no        int            not null,
    product_id     uuid references products (id),
    description    varchar(255)   not null,
    quantity       numeric(18, 3) not null,
    unit_price     numeric(18, 2) not null,
    discount_rate  numeric(5, 2)  not null default 0,
    tax_rate       numeric(5, 2)  not null default 0,
    net_amount     numeric(18, 2) not null,
    tax_amount     numeric(18, 2) not null,
    processed_qty  numeric(18, 3) not null default 0,
    source_line_id uuid,
    constraint ck_trade_lines_qty check (quantity > 0),
    constraint ck_trade_lines_price check (unit_price >= 0),
    constraint ck_trade_lines_rates check (discount_rate between 0 and 100 and tax_rate between 0 and 100)
);
create index ix_trade_lines_document on trade_lines (document_id, line_no);
select csme_protect('trade_lines');

create table payments
(
    id              uuid primary key,
    company_id      uuid           not null references companies (id),
    document_id     uuid           not null references trade_documents (id),
    amount          numeric(18, 2) not null,
    method_id       uuid           not null references payment_methods (id),
    reference       varchar(64),
    paid_on         date           not null default current_date,
    cash_session_id uuid references cash_sessions (id),
    bank_account_id uuid references bank_accounts (id),
    note            varchar(255),
    user_email      varchar(254),
    created_at      timestamptz    not null default now(),
    constraint ck_payments_amount check (amount <> 0)
);
create index ix_payments_document on payments (document_id);
create index ix_payments_company_date on payments (company_id, paid_on desc);
select csme_protect('payments');
revoke update, delete on payments from ${app_role};

-- Objectifs et commissions des commerciaux, par mois.
create table sales_targets
(
    id              uuid primary key,
    company_id      uuid           not null references companies (id),
    user_id         uuid           not null references users (id),
    month           date           not null,
    target_amount   numeric(18, 2) not null,
    commission_rate numeric(5, 2)  not null default 0,
    constraint uq_sales_targets unique (company_id, user_id, month),
    constraint ck_sales_targets check (target_amount >= 0 and commission_rate between 0 and 100)
);
select csme_protect('sales_targets');

-- -------------------------------------------------------------------------------------
-- Comptabilité (plan comptable configurable, journaux, écritures, périodes)
-- -------------------------------------------------------------------------------------
create table accounts
(
    id         uuid primary key,
    company_id uuid         not null references companies (id),
    code       varchar(16)  not null,
    name       varchar(160) not null,
    type       varchar(10)  not null,
    active     boolean      not null default true,
    created_at timestamptz  not null default now(),
    constraint uq_accounts_code unique (company_id, code),
    constraint ck_accounts_type check (type in ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE'))
);
select csme_protect('accounts');

create table journal_entries
(
    id          uuid primary key,
    company_id  uuid         not null references companies (id),
    journal     varchar(4)   not null,
    number      varchar(32)  not null,
    entry_date  date         not null,
    label       varchar(255) not null,
    reference   varchar(64),
    source_type varchar(32),
    source_id   uuid,
    reversal_of uuid references journal_entries (id),
    user_email  varchar(254),
    created_at  timestamptz  not null default now(),
    constraint uq_journal_entries_number unique (company_id, number),
    constraint ck_journal_entries_journal check (journal in ('VT', 'AC', 'CA', 'BQ', 'OD', 'PA'))
);
create index ix_journal_entries_date on journal_entries (company_id, entry_date desc);
select csme_protect('journal_entries');
revoke update, delete on journal_entries from ${app_role};

create table journal_lines
(
    id           bigint generated always as identity primary key,
    company_id   uuid           not null references companies (id),
    entry_id     uuid           not null references journal_entries (id),
    account_code varchar(16)    not null,
    label        varchar(255),
    debit        numeric(18, 2) not null default 0,
    credit       numeric(18, 2) not null default 0,
    partner      varchar(200),
    constraint ck_journal_lines_amounts check (debit >= 0 and credit >= 0 and (debit > 0 or credit > 0)
        and not (debit > 0 and credit > 0))
);
create index ix_journal_lines_entry on journal_lines (entry_id);
create index ix_journal_lines_account on journal_lines (company_id, account_code);
select csme_protect('journal_lines');
revoke update, delete on journal_lines from ${app_role};

create table accounting_periods
(
    company_id uuid        not null references companies (id),
    period     date        not null,
    closed_at  timestamptz not null default now(),
    closed_by  varchar(254),
    primary key (company_id, period)
);
select csme_protect('accounting_periods');

-- Refus d'écrire dans une période clôturée, quel que soit le chemin.
create or replace function csme_check_open_period() returns trigger
    language plpgsql as
$$
begin
    if exists (select 1 from accounting_periods p
               where p.company_id = new.company_id and p.period = date_trunc('month', new.entry_date)::date) then
        raise exception 'Période comptable clôturée' using errcode = '23514';
    end if;
    return new;
end
$$;
create trigger trg_journal_entries_period
    before insert on journal_entries
    for each row execute function csme_check_open_period();

-- Équilibre débit = crédit vérifié à la fin de la transaction.
create or replace function csme_check_balanced() returns trigger
    language plpgsql as
$$
declare
    d numeric;
    c numeric;
begin
    select coalesce(sum(debit), 0), coalesce(sum(credit), 0) into d, c from journal_lines where entry_id = new.entry_id;
    if d <> c then
        raise exception 'Écriture déséquilibrée (débit %, crédit %)', d, c using errcode = '23514';
    end if;
    return null;
end
$$;
create constraint trigger trg_journal_lines_balanced
    after insert on journal_lines deferrable initially deferred
    for each row execute function csme_check_balanced();

-- -------------------------------------------------------------------------------------
-- Finances : dépenses et budgets
-- -------------------------------------------------------------------------------------
create table expenses
(
    id              uuid primary key,
    company_id      uuid           not null references companies (id),
    number          varchar(32)    not null,
    spent_on        date           not null,
    category        varchar(80)    not null,
    account_code    varchar(16)    not null,
    label           varchar(255)   not null,
    amount          numeric(18, 2) not null,
    method_id       uuid           not null references payment_methods (id),
    supplier_id     uuid references suppliers (id),
    agency_id       uuid references agencies (id),
    reference       varchar(64),
    cash_session_id uuid references cash_sessions (id),
    bank_account_id uuid references bank_accounts (id),
    user_email      varchar(254),
    created_at      timestamptz    not null default now(),
    constraint uq_expenses_number unique (company_id, number),
    constraint ck_expenses_amount check (amount > 0)
);
create index ix_expenses_date on expenses (company_id, spent_on desc);
select csme_protect('expenses');
revoke update, delete on expenses from ${app_role};

create table budgets
(
    id         uuid primary key,
    company_id uuid           not null references companies (id),
    year       int            not null,
    category   varchar(80)    not null,
    amount     numeric(18, 2) not null,
    constraint uq_budgets unique (company_id, year, category),
    constraint ck_budgets_amount check (amount >= 0)
);
select csme_protect('budgets');

-- -------------------------------------------------------------------------------------
-- Ressources humaines
-- -------------------------------------------------------------------------------------
create table employees
(
    id             uuid primary key,
    company_id     uuid           not null references companies (id),
    matricule      varchar(32)    not null,
    first_name     varchar(80)    not null,
    last_name      varchar(80)    not null,
    job_title      varchar(120),
    department_id  uuid references departments (id),
    agency_id      uuid references agencies (id),
    user_id        uuid references users (id),
    phone          varchar(40),
    email          varchar(254),
    address        varchar(255),
    birth_date     date,
    hire_date      date           not null,
    contract_type  varchar(12)    not null,
    contract_end   date,
    base_salary    numeric(18, 2) not null default 0,
    allowances     numeric(18, 2) not null default 0,
    leave_balance  numeric(6, 2)  not null default 0,
    status         varchar(12)    not null default 'ACTIVE',
    exit_date      date,
    created_at     timestamptz    not null default now(),
    updated_at     timestamptz    not null default now(),
    version        bigint         not null default 0,
    constraint uq_employees_matricule unique (company_id, matricule),
    constraint ck_employees_contract check (contract_type in ('CDI', 'CDD', 'STAGE', 'CONSULTANT', 'JOURNALIER')),
    constraint ck_employees_status check (status in ('ACTIVE', 'SUSPENDED', 'LEFT')),
    constraint ck_employees_salary check (base_salary >= 0 and allowances >= 0)
);
select csme_protect('employees');

create table leave_requests
(
    id          uuid primary key,
    company_id  uuid          not null references companies (id),
    employee_id uuid          not null references employees (id),
    kind        varchar(16)   not null,
    start_date  date          not null,
    end_date    date          not null,
    days        numeric(6, 2) not null,
    reason      varchar(500),
    status      varchar(10)   not null default 'PENDING',
    decided_by  varchar(254),
    decided_at  timestamptz,
    decision_note varchar(500),
    created_at  timestamptz   not null default now(),
    constraint ck_leave_kind check (kind in ('ANNUAL', 'SICK', 'MATERNITY', 'PATERNITY', 'UNPAID', 'OTHER')),
    constraint ck_leave_status check (status in ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    constraint ck_leave_dates check (end_date >= start_date and days > 0)
);
select csme_protect('leave_requests');

-- Paramètres de paie configurables (aucun taux légal imposé par le logiciel).
create table payroll_settings
(
    company_id             uuid primary key references companies (id),
    employee_social_rate   numeric(5, 2) not null default 0,
    employer_social_rate   numeric(5, 2) not null default 0,
    income_tax_rate        numeric(5, 2) not null default 0,
    annual_leave_days      numeric(5, 2) not null default 18,
    constraint ck_payroll_rates check (employee_social_rate between 0 and 100 and employer_social_rate between 0 and 100
        and income_tax_rate between 0 and 100)
);
select csme_protect('payroll_settings');

create table payroll_runs
(
    id           uuid primary key,
    company_id   uuid           not null references companies (id),
    period       date           not null,
    status       varchar(10)    not null default 'DRAFT',
    gross_total  numeric(18, 2) not null default 0,
    net_total    numeric(18, 2) not null default 0,
    employer_total numeric(18, 2) not null default 0,
    validated_at timestamptz,
    validated_by varchar(254),
    created_at   timestamptz    not null default now(),
    constraint uq_payroll_runs unique (company_id, period),
    constraint ck_payroll_status check (status in ('DRAFT', 'VALIDATED'))
);
select csme_protect('payroll_runs');

create table payslips
(
    id                uuid primary key,
    company_id        uuid           not null references companies (id),
    run_id            uuid           not null references payroll_runs (id) on delete cascade,
    employee_id       uuid           not null references employees (id),
    base_salary       numeric(18, 2) not null,
    allowances        numeric(18, 2) not null,
    bonus             numeric(18, 2) not null default 0,
    deductions        numeric(18, 2) not null default 0,
    gross             numeric(18, 2) not null,
    employee_social   numeric(18, 2) not null,
    income_tax        numeric(18, 2) not null,
    net               numeric(18, 2) not null,
    employer_social   numeric(18, 2) not null,
    constraint uq_payslips unique (run_id, employee_id)
);
select csme_protect('payslips');

-- -------------------------------------------------------------------------------------
-- Patrimoine (immobilisations, véhicules, matériel)
-- -------------------------------------------------------------------------------------
create table assets
(
    id               uuid primary key,
    company_id       uuid           not null references companies (id),
    code             varchar(32)    not null,
    name             varchar(200)   not null,
    category         varchar(16)    not null,
    acquired_on      date           not null,
    cost             numeric(18, 2) not null,
    useful_life_years int           not null,
    agency_id        uuid references agencies (id),
    employee_id      uuid references employees (id),
    serial_number    varchar(120),
    status           varchar(12)    not null default 'IN_SERVICE',
    disposed_on      date,
    notes            varchar(1000),
    created_at       timestamptz    not null default now(),
    updated_at       timestamptz    not null default now(),
    version          bigint         not null default 0,
    constraint uq_assets_code unique (company_id, code),
    constraint ck_assets_category check (category in ('BUILDING', 'VEHICLE', 'EQUIPMENT', 'IT', 'FURNITURE', 'LAND', 'OTHER')),
    constraint ck_assets_status check (status in ('IN_SERVICE', 'MAINTENANCE', 'DISPOSED')),
    constraint ck_assets_values check (cost >= 0 and useful_life_years >= 0)
);
select csme_protect('assets');

create table asset_events
(
    id          uuid primary key,
    company_id  uuid           not null references companies (id),
    asset_id    uuid           not null references assets (id) on delete cascade,
    kind        varchar(12)    not null,
    occurred_on date           not null,
    cost        numeric(18, 2) not null default 0,
    note        varchar(500)   not null,
    user_email  varchar(254),
    created_at  timestamptz    not null default now(),
    constraint ck_asset_events_kind check (kind in ('MAINTENANCE', 'REPAIR', 'INCIDENT', 'INSPECTION', 'TRANSFER'))
);
select csme_protect('asset_events');

-- -------------------------------------------------------------------------------------
-- CRM et marketing
-- -------------------------------------------------------------------------------------
create table opportunities
(
    id             uuid primary key,
    company_id     uuid           not null references companies (id),
    title          varchar(200)   not null,
    customer_id    uuid references customers (id),
    prospect_name  varchar(200),
    contact        varchar(200),
    phone          varchar(40),
    email          varchar(254),
    amount         numeric(18, 2) not null default 0,
    stage          varchar(12)    not null default 'NEW',
    expected_close date,
    owner_id       uuid references users (id),
    source         varchar(80),
    campaign_id    uuid,
    notes          varchar(1000),
    lost_reason    varchar(255),
    created_at     timestamptz    not null default now(),
    updated_at     timestamptz    not null default now(),
    version        bigint         not null default 0,
    constraint ck_opportunities_stage check (stage in ('NEW', 'QUALIFIED', 'PROPOSAL', 'NEGOTIATION', 'WON', 'LOST')),
    constraint ck_opportunities_party check (customer_id is not null or prospect_name is not null)
);
select csme_protect('opportunities');

create table campaigns
(
    id          uuid primary key,
    company_id  uuid           not null references companies (id),
    name        varchar(200)   not null,
    channel     varchar(12)    not null,
    status      varchar(10)    not null default 'PLANNED',
    start_date  date           not null,
    end_date    date,
    budget      numeric(18, 2) not null default 0,
    spent       numeric(18, 2) not null default 0,
    audience    varchar(255),
    reach       int            not null default 0,
    notes       varchar(1000),
    created_at  timestamptz    not null default now(),
    updated_at  timestamptz    not null default now(),
    version     bigint         not null default 0,
    constraint ck_campaigns_channel check (channel in ('SMS', 'EMAIL', 'SOCIAL', 'RADIO', 'TV', 'FLYER', 'EVENT', 'OTHER')),
    constraint ck_campaigns_status check (status in ('PLANNED', 'RUNNING', 'DONE', 'CANCELLED')),
    constraint ck_campaigns_money check (budget >= 0 and spent >= 0 and reach >= 0)
);
select csme_protect('campaigns');

alter table opportunities add constraint fk_opportunities_campaign foreign key (campaign_id) references campaigns (id);

-- -------------------------------------------------------------------------------------
-- Productivité : tâches
-- -------------------------------------------------------------------------------------
create table tasks
(
    id          uuid primary key,
    company_id  uuid         not null references companies (id),
    title       varchar(200) not null,
    description varchar(2000),
    status      varchar(12)  not null default 'TODO',
    priority    varchar(8)   not null default 'NORMAL',
    assignee_id uuid references users (id),
    due_date    date,
    created_by  varchar(254),
    done_at     timestamptz,
    created_at  timestamptz  not null default now(),
    updated_at  timestamptz  not null default now(),
    version     bigint       not null default 0,
    constraint ck_tasks_status check (status in ('TODO', 'IN_PROGRESS', 'DONE')),
    constraint ck_tasks_priority check (priority in ('LOW', 'NORMAL', 'HIGH', 'URGENT'))
);
select csme_protect('tasks');
