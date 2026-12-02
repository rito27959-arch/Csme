-- =====================================================================================
-- CSME ERP — V4 : clients, fournisseurs, catalogue produits, entrepôts et stocks.
-- =====================================================================================

-- Protection standard d'une table métier : Row Level Security par entreprise + droits de l'API.
create or replace function csme_protect(tbl regclass) returns void
    language plpgsql as
$$
begin
    execute format('alter table %s enable row level security', tbl);
    execute format('alter table %s force row level security', tbl);
    execute format('create policy tenant_isolation on %s using (csme_is_system() or company_id = csme_current_company()) '
                       || 'with check (csme_is_system() or company_id = csme_current_company())', tbl);
    execute format('grant select, insert, update, delete on %s to ${app_role}', tbl);
end
$$;

-- Politique de stock négatif (désactivée par défaut, cahier des charges §11).
alter table companies add column allow_negative_stock boolean not null default false;

-- -------------------------------------------------------------------------------------
-- Clients
-- -------------------------------------------------------------------------------------
create table customers
(
    id           uuid primary key,
    company_id   uuid           not null references companies (id),
    code         varchar(32)    not null,
    name         varchar(200)   not null,
    kind         varchar(16)    not null default 'COMPANY',
    phone        varchar(40),
    email        varchar(254),
    address      varchar(255),
    city         varchar(120),
    tax_id       varchar(64),
    credit_limit numeric(18, 2),
    notes        varchar(1000),
    active       boolean        not null default true,
    created_at   timestamptz    not null default now(),
    updated_at   timestamptz    not null default now(),
    version      bigint         not null default 0,
    constraint uq_customers_code unique (company_id, code),
    constraint ck_customers_kind check (kind in ('INDIVIDUAL', 'COMPANY')),
    constraint ck_customers_credit check (credit_limit is null or credit_limit >= 0)
);
create index ix_customers_company_name on customers (company_id, lower(name));
select csme_protect('customers');

-- -------------------------------------------------------------------------------------
-- Fournisseurs
-- -------------------------------------------------------------------------------------
create table suppliers
(
    id         uuid primary key,
    company_id uuid         not null references companies (id),
    code       varchar(32)  not null,
    name       varchar(200) not null,
    contact    varchar(160),
    phone      varchar(40),
    email      varchar(254),
    address    varchar(255),
    city       varchar(120),
    tax_id     varchar(64),
    notes      varchar(1000),
    active     boolean      not null default true,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now(),
    version    bigint       not null default 0,
    constraint uq_suppliers_code unique (company_id, code)
);
create index ix_suppliers_company_name on suppliers (company_id, lower(name));
select csme_protect('suppliers');

-- -------------------------------------------------------------------------------------
-- Catalogue
-- -------------------------------------------------------------------------------------
create table product_categories
(
    id         uuid primary key,
    company_id uuid         not null references companies (id),
    name       varchar(120) not null,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now(),
    version    bigint       not null default 0,
    constraint uq_product_categories_name unique (company_id, name)
);
select csme_protect('product_categories');

create table products
(
    id             uuid primary key,
    company_id     uuid           not null references companies (id),
    sku            varchar(64)    not null,
    barcode        varchar(64),
    name           varchar(200)   not null,
    description    varchar(2000),
    category_id    uuid references product_categories (id),
    brand          varchar(120),
    unit           varchar(24)    not null default 'unité',
    purchase_price numeric(18, 2) not null default 0,
    sale_price     numeric(18, 2) not null default 0,
    tax_rate       numeric(5, 2)  not null default 0,
    min_stock      numeric(18, 3) not null default 0,
    track_stock    boolean        not null default true,
    active         boolean        not null default true,
    created_at     timestamptz    not null default now(),
    updated_at     timestamptz    not null default now(),
    version        bigint         not null default 0,
    constraint uq_products_sku unique (company_id, sku),
    constraint ck_products_prices check (purchase_price >= 0 and sale_price >= 0),
    constraint ck_products_tax check (tax_rate >= 0 and tax_rate <= 100),
    constraint ck_products_min check (min_stock >= 0)
);
create unique index uq_products_barcode on products (company_id, barcode) where barcode is not null;
create index ix_products_company_name on products (company_id, lower(name));
select csme_protect('products');

-- -------------------------------------------------------------------------------------
-- Entrepôts et niveaux de stock
-- -------------------------------------------------------------------------------------
create table warehouses
(
    id         uuid primary key,
    company_id uuid         not null references companies (id),
    agency_id  uuid         not null references agencies (id),
    code       varchar(32)  not null,
    name       varchar(160) not null,
    active     boolean      not null default true,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now(),
    version    bigint       not null default 0,
    constraint uq_warehouses_code unique (company_id, code)
);
select csme_protect('warehouses');

create table stock_levels
(
    company_id   uuid           not null references companies (id),
    product_id   uuid           not null references products (id),
    warehouse_id uuid           not null references warehouses (id),
    quantity     numeric(18, 3) not null default 0,
    updated_at   timestamptz    not null default now(),
    primary key (product_id, warehouse_id)
);
create index ix_stock_levels_company on stock_levels (company_id);
select csme_protect('stock_levels');

-- Mouvements : historique immuable (cahier des charges §11 — produit, quantité, entrepôt, type,
-- date, utilisateur, document d'origine, motif).
create table stock_movements
(
    id           bigint generated always as identity primary key,
    company_id   uuid           not null references companies (id),
    product_id   uuid           not null references products (id),
    warehouse_id uuid           not null references warehouses (id),
    kind         varchar(24)    not null,
    quantity     numeric(18, 3) not null,
    balance      numeric(18, 3) not null,
    unit_cost    numeric(18, 2),
    reference    varchar(64),
    reason       varchar(255),
    user_id      uuid,
    user_email   varchar(254),
    occurred_at  timestamptz    not null default now(),
    constraint ck_stock_movements_kind check (kind in ('ENTRY', 'EXIT', 'TRANSFER_IN', 'TRANSFER_OUT', 'ADJUSTMENT',
                                                       'DAMAGED', 'EXPIRED', 'SALE', 'SALE_RETURN', 'PURCHASE',
                                                       'PURCHASE_RETURN')),
    constraint ck_stock_movements_quantity check (quantity <> 0)
);
create index ix_stock_movements_product on stock_movements (company_id, product_id, occurred_at desc);
create index ix_stock_movements_time on stock_movements (company_id, occurred_at desc);
select csme_protect('stock_movements');
revoke update, delete on stock_movements from ${app_role};

-- Cohérence : un entrepôt appartient à une agence de la même entreprise.
create or replace function csme_check_warehouse_agency() returns trigger
    language plpgsql as
$$
begin
    if not exists (select 1 from agencies a where a.id = new.agency_id and a.company_id = new.company_id) then
        raise exception 'Agence étrangère à l''entreprise' using errcode = '23514';
    end if;
    return new;
end
$$;
create trigger trg_warehouses_agency
    before insert or update of agency_id on warehouses
    for each row execute function csme_check_warehouse_agency();

-- Numérotation continue des documents par entreprise (clients, produits, factures…).
create table document_sequences
(
    company_id uuid        not null references companies (id),
    key        varchar(32) not null,
    next_value bigint      not null,
    primary key (company_id, key)
);
select csme_protect('document_sequences');
