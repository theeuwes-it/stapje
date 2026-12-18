-- Stapje: grenzen aan wat er in de database kan, en hulpfuncties niet meer aan te roepen zonder in te loggen.
--
-- Waarom: iedereen met een Google-account kan een account maken. Zonder grenzen kan zo iemand onbeperkt
-- veel of onzinnige gegevens opslaan (en de database laten vollopen). De grenzen liggen ruim boven wat
-- de app toelaat (zie InputLimits in composeApp/.../model/Models.kt), zodat gewone gebruikers er nooit
-- tegenaan lopen.
--
-- Wordt een grens overschreden, dan weigert de database de wijziging met foutcode 23514; de app meldt
-- dan dat de server een deel van de gegevens weigert.
--
-- Deze migratie kan veilig opnieuw worden uitgevoerd.

-- ---------------------------------------------------------------------------------------------
-- 1. Hulpfuncties alleen voor ingelogde gebruikers
-- ---------------------------------------------------------------------------------------------
-- Functies in het schema public zijn standaard voor iedereen aan te roepen via /rest/v1/rpc, ook met
-- alleen de publieke sleutel. De omzetfuncties hebben we alleen nodig in de triggers, die draaien als
-- de ingelogde gebruiker; die houdt dus wel toegang.

revoke execute on function public.stapje_legacy_activity_id(text) from public, anon;
revoke execute on function public.stapje_merge_activity_log(jsonb, text[], boolean, double precision, text)
    from public, anon;
revoke execute on function public.stapje_merge_metric_scores(jsonb, jsonb) from public, anon;
revoke execute on function public.stapje_normalize_settings(jsonb) from public, anon;
revoke execute on function public.stapje_day_entries_from_legacy() from public, anon;
revoke execute on function public.stapje_user_settings_from_legacy() from public, anon;

grant execute on function public.stapje_legacy_activity_id(text) to authenticated, service_role;
grant execute on function public.stapje_merge_activity_log(jsonb, text[], boolean, double precision, text)
    to authenticated, service_role;
grant execute on function public.stapje_merge_metric_scores(jsonb, jsonb) to authenticated, service_role;
grant execute on function public.stapje_normalize_settings(jsonb) to authenticated, service_role;

-- Nieuwe functies die we hierna (of in latere migraties) maken: niet meer automatisch voor iedereen.
-- Geldt voor functies die deze rol (postgres) maakt. De eerste regel haalt het ingebouwde recht voor
-- PUBLIC weg (dat kan alleen zonder "in schema"); de tweede het recht dat Supabase in public aan anon
-- geeft. Ingelogde gebruikers (authenticated) en service_role houden hun recht in public.
alter default privileges revoke execute on functions from public;
alter default privileges in schema public revoke execute on functions from anon;

-- ---------------------------------------------------------------------------------------------
-- 2. Controle van de scores
-- ---------------------------------------------------------------------------------------------

-- {"OCHTEND": {"<metriek-id>": 0..10, ...}, "MIDDAG": {...}, "AVOND": {...}}. Ook voor de oude kolom
-- scores ({"OCHTEND": {"painOverall": 3, ...}}). Een lege score (null) mag: de omzetting van oudere
-- gegevens kan die maken. CASE in plaats van OR, omdat SQL OR niet altijd van links naar rechts afwerkt.
create or replace function public.stapje_valid_scores(s jsonb)
    returns boolean
    language sql
    immutable
    set search_path = ''
as $$
    select case
        when jsonb_typeof(s) is distinct from 'object' then false
        else not exists (
            select 1
              from jsonb_each(s) as p(period, v)
             where case
                       when p.period not in ('OCHTEND', 'MIDDAG', 'AVOND') then true
                       when jsonb_typeof(p.v) <> 'object' then true
                       else exists (
                           select 1
                             from jsonb_each(p.v) as m(id, x)
                            where case jsonb_typeof(m.x)
                                      when 'null' then false
                                      when 'number' then not ((m.x)::numeric between 0 and 10
                                                              and (m.x)::numeric = trunc((m.x)::numeric))
                                      else true
                                  end
                       )
                   end
        )
    end
$$;

revoke execute on function public.stapje_valid_scores(jsonb) from public, anon;
grant execute on function public.stapje_valid_scores(jsonb) to authenticated, service_role;

-- ---------------------------------------------------------------------------------------------
-- 3. Grenzen per rij
-- ---------------------------------------------------------------------------------------------
-- NOT VALID: nieuwe en gewijzigde rijen worden gecontroleerd, bestaande rijen (nog) niet. Onderaan
-- proberen we ze alsnog te valideren.

alter table public.day_entries
    drop constraint if exists stapje_date_range,
    add constraint stapje_date_range check (date between '2000-01-01' and '2100-12-31') not valid,
    drop constraint if exists stapje_hours_range,
    add constraint stapje_hours_range check (
        (hours is null or hours between 0 and 24)
        and rest_hours between 0 and 24
        and lab_hours between 0 and 24
    ) not valid,
    drop constraint if exists stapje_text_length,
    add constraint stapje_text_length check (
        char_length(note) <= 10000
        and char_length(lab_description) <= 10000
    ) not valid,
    drop constraint if exists stapje_activities_size,
    add constraint stapje_activities_size check (
        cardinality(activities) <= 100
        and octet_length(activities::text) <= 16384
    ) not valid,
    drop constraint if exists stapje_activity_log_size,
    add constraint stapje_activity_log_size check (
        jsonb_typeof(activity_log) = 'array'
        and jsonb_array_length(activity_log) <= 100
        and octet_length(activity_log::text) <= 65536
    ) not valid,
    drop constraint if exists stapje_scores_valid,
    add constraint stapje_scores_valid check (
        public.stapje_valid_scores(metric_scores)
        and octet_length(metric_scores::text) <= 65536
        and public.stapje_valid_scores(scores)
        and octet_length(scores::text) <= 16384
    ) not valid,
    drop constraint if exists stapje_updated_at_valid,
    add constraint stapje_updated_at_valid check (updated_at_ms >= 0) not valid;

alter table public.user_settings
    drop constraint if exists stapje_settings_size,
    add constraint stapje_settings_size check (
        jsonb_typeof(data) = 'object'
        and octet_length(data::text) <= 262144
    ) not valid,
    drop constraint if exists stapje_settings_updated_at_valid,
    add constraint stapje_settings_updated_at_valid check (updated_at_ms >= 0) not valid;

-- ---------------------------------------------------------------------------------------------
-- 4. Grens per account: hoeveel dagen en hoeveel ruimte in totaal
-- ---------------------------------------------------------------------------------------------
-- 10.000 dagen is ruim 27 jaar elke dag; 20 MB is bij normaal gebruik (zo'n 1 kB per dag) meer dan
-- een mensenleven. Eén controle per opdracht (niet per rij), zodat een eerste synchronisatie met
-- honderden dagen snel blijft. De telling ziet door Row Level Security alleen de eigen rijen; voor
-- beheer en migraties (geen ingelogde gebruiker) geldt geen grens.

create or replace function public.stapje_check_quota()
    returns trigger
    language plpgsql
    set search_path = ''
as $$
declare
    uid uuid := auth.uid();
    row_count bigint;
    total_bytes bigint;
begin
    if uid is null then
        return null;
    end if;
    select count(*), coalesce(sum(pg_column_size(d.*)), 0)
      into row_count, total_bytes
      from public.day_entries d
     where d.user_id = uid;
    if row_count > 10000 then
        raise exception 'Stapje: te veel dagen voor dit account (%, maximaal 10000)', row_count
            using errcode = '23514';
    end if;
    if total_bytes > 20 * 1024 * 1024 then
        raise exception 'Stapje: te veel gegevens voor dit account (% bytes, maximaal 20 MB)', total_bytes
            using errcode = '23514';
    end if;
    return null;
end
$$;

revoke execute on function public.stapje_check_quota() from public, anon;

drop trigger if exists stapje_day_entries_quota on public.day_entries;
create trigger stapje_day_entries_quota
    after insert or update on public.day_entries
    for each statement execute function public.stapje_check_quota();

-- ---------------------------------------------------------------------------------------------
-- 5. Bestaande rijen valideren
-- ---------------------------------------------------------------------------------------------
-- Voldoen bestaande rijen niet, dan blijft die grens NOT VALID (nieuwe wijzigingen worden wel
-- gecontroleerd) en volgt een melding. Zoek de rijen dan op en valideer later opnieuw met
--   alter table public.<tabel> validate constraint <naam>;

do $$
declare
    c record;
begin
    for c in
        select conrelid::regclass as tbl, conname
          from pg_constraint
         where conrelid in ('public.day_entries'::regclass, 'public.user_settings'::regclass)
           and conname like 'stapje\_%'
           and not convalidated
    loop
        begin
            execute format('alter table %s validate constraint %I', c.tbl, c.conname);
        exception when check_violation then
            raise notice 'Bestaande rijen in % voldoen niet aan %; die grens geldt alleen voor nieuwe wijzigingen.',
                c.tbl, c.conname;
        end;
    end loop;
end
$$;
