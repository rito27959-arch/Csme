-- =====================================================================================
-- CSME ERP — V0.1 : rôle d'exécution de l'API.
--
-- Crée le rôle ${app_role} s'il n'existe pas encore (hébergement où seul un compte
-- administrateur est fourni, comme Railway). Sans effet si le rôle a déjà été créé par
-- database/init/01-roles.sql (développement local, CI).
-- Le rôle n'est ni superutilisateur ni propriétaire : la Row Level Security s'applique.
-- =====================================================================================
do
$$
begin
    if not exists (select 1 from pg_roles where rolname = '${app_role}') then
        execute format('create role %I login password %L nosuperuser nocreatedb nocreaterole noinherit',
                       '${app_role}', '${app_role_password}');
    end if;
end
$$;
