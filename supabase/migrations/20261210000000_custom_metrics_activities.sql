-- Stapje: zelf in te stellen metrieken, en activiteiten met uren en omschrijving (zoals Labwerk).
--
-- Nieuwe kolommen in day_entries:
--   activity_log  [{"activityId": "...", "name": "...", "hours": 1.5 | null, "description": "..."}]
--   metric_scores {"OCHTEND": {"<metriek-id>": 0..10, ...}, ...}
-- De oude kolommen (activities, lab_work, lab_hours, lab_description, scores) blijven bestaan en
-- worden door de nieuwe app ook gevuld, zodat oudere app-versies blijven werken. Schrijft een oudere
-- versie alleen de oude kolommen, dan zet een trigger dat om naar de nieuwe.
--
-- In user_settings.data komen de sleutels "metrics" en "activityTypes" erbij.
--
-- De omzetting is gelijk aan die in de app (composeApp/.../model/Legacy.kt en Settings.normalized());
-- houd die twee gelijk. Deze migratie kan veilig opnieuw worden uitgevoerd.

alter table public.day_entries
    add column if not exists activity_log  jsonb not null default '[]'::jsonb,
    add column if not exists metric_scores jsonb not null default '{}'::jsonb;

-- ---------------------------------------------------------------------------------------------
-- Omzetfuncties (puur: lezen geen tabellen)
-- ---------------------------------------------------------------------------------------------

-- Id van een activiteit uit de eerste versie; een zelf toegevoegde "Labwerk" valt samen met de schakelaar.
create or replace function public.stapje_legacy_activity_id(name text)
    returns text
    language sql
    immutable
    set search_path = ''
as $$
    select case when lower(name) = 'labwerk' then 'lab' else 'legacy:' || name end
$$;

-- Oude activiteitkolommen -> activity_log. Bestaande regels uit old_log (met dezelfde naam) blijven
-- behouden, zodat uren en omschrijvingen niet verloren gaan als een oudere app-versie de dag opslaat.
create or replace function public.stapje_merge_activity_log(
    old_log jsonb,
    names text[],
    lab_work boolean,
    lab_hours double precision,
    lab_description text
)
    returns jsonb
    language sql
    immutable
    set search_path = ''
as $$
    with named as (
        select t.ord,
               public.stapje_legacy_activity_id(t.n) as legacy_id,
               coalesce(
                   (select e from jsonb_array_elements(coalesce(old_log, '[]'::jsonb)) e
                     where e ->> 'name' = t.n and e ->> 'activityId' <> 'lab' limit 1),
                   jsonb_build_object(
                       'activityId', public.stapje_legacy_activity_id(t.n),
                       'name', t.n,
                       'hours', null,
                       'description', ''
                   )
               ) as e
          from unnest(coalesce(names, '{}'::text[])) with ordinality as t(n, ord)
    ),
    first_named as (
        select distinct on (legacy_id) ord, e
          from named
         where not (lab_work and e ->> 'activityId' = 'lab')
         order by legacy_id, ord
    ),
    lab as (
        select 2147483647::bigint as ord,
               coalesce(
                   (select e from jsonb_array_elements(coalesce(old_log, '[]'::jsonb)) e
                     where e ->> 'activityId' = 'lab' limit 1),
                   jsonb_build_object('activityId', 'lab', 'name', 'Labwerk')
               ) || jsonb_build_object('hours', lab_hours, 'description', coalesce(lab_description, '')) as e
         where lab_work
    )
    select coalesce(jsonb_agg(e order by ord), '[]'::jsonb)
      from (select ord, e from first_named union all select ord, e from lab) x
$$;

-- Oude scores {"OCHTEND": {"painOverall": 3, ...}} -> metric_scores. Scores van andere metrieken in
-- old_scores blijven staan. Een dagdeel dat een oudere versie kon zien (alle vier de oude scores
-- ingevuld) en dat nu ontbreekt, is daar gewist en verdwijnt dus ook.
create or replace function public.stapje_merge_metric_scores(old_scores jsonb, legacy jsonb)
    returns jsonb
    language sql
    immutable
    set search_path = ''
as $$
    select coalesce(jsonb_object_agg(k, v), '{}'::jsonb)
      from (
          select l.k,
                 coalesce(coalesce(old_scores, '{}'::jsonb) -> l.k, '{}'::jsonb) || jsonb_build_object(
                     'pain', l.v -> 'painOverall',
                     'back', l.v -> 'backPain',
                     'energy', l.v -> 'energy',
                     'mood', l.v -> 'mood'
                 ) as v
            from jsonb_each(coalesce(legacy, '{}'::jsonb)) as l(k, v)
          union all
          select o.k, o.v
            from jsonb_each(coalesce(old_scores, '{}'::jsonb)) as o(k, v)
           where not coalesce(legacy, '{}'::jsonb) ? o.k
             and not o.v ?& array['pain', 'back', 'energy', 'mood']
      ) x
$$;

-- Instellingen van de eerste versie aanvullen met metrics en activityTypes.
create or replace function public.stapje_normalize_settings(data jsonb)
    returns jsonb
    language sql
    immutable
    set search_path = ''
as $$
    with names as (
        select n, ord
          from jsonb_array_elements_text(coalesce(data -> 'activities', '[]'::jsonb)) with ordinality as t(n, ord)
    ),
    first_names as (
        select distinct on (public.stapje_legacy_activity_id(n)) n, ord
          from names
         order by public.stapje_legacy_activity_id(n), ord
    ),
    types as (
        select ord, jsonb_build_object('id', public.stapje_legacy_activity_id(n), 'name', n, 'archived', false) as t
          from first_names
        union all
        select 2147483647, jsonb_build_object('id', 'lab', 'name', 'Labwerk', 'archived', false)
         where not exists (select 1 from first_names where public.stapje_legacy_activity_id(n) = 'lab')
    )
    select data
        || case when data ? 'activityTypes' and jsonb_typeof(data -> 'activityTypes') = 'array' then '{}'::jsonb
                else jsonb_build_object('activityTypes', (select jsonb_agg(t order by ord) from types)) end
        || case when data ? 'metrics' and jsonb_typeof(data -> 'metrics') = 'array' then '{}'::jsonb
                else jsonb_build_object('metrics', jsonb_build_array(
                    jsonb_build_object('id', 'pain', 'name', 'Pijn algemeen', 'lowLabel', 'geen pijn',
                                       'highLabel', 'ergst denkbaar', 'highIsGood', false, 'archived', false),
                    jsonb_build_object('id', 'back', 'name', 'Rugpijn', 'lowLabel', 'geen',
                                       'highLabel', 'ergst denkbaar', 'highIsGood', false, 'archived', false),
                    jsonb_build_object('id', 'energy', 'name', 'Energie', 'lowLabel', 'leeg',
                                       'highLabel', 'vol energie', 'highIsGood', true, 'archived', false),
                    jsonb_build_object('id', 'mood', 'name', 'Gevoel', 'lowLabel', 'slecht',
                                       'highLabel', 'heel goed', 'highIsGood', true, 'archived', false)
                )) end
$$;

-- ---------------------------------------------------------------------------------------------
-- Bestaande gegevens omzetten
-- ---------------------------------------------------------------------------------------------

update public.day_entries
   set activity_log = public.stapje_merge_activity_log('[]'::jsonb, activities, lab_work, lab_hours, lab_description)
 where not deleted
   and activity_log = '[]'::jsonb
   and (cardinality(activities) > 0 or lab_work);

update public.day_entries
   set metric_scores = public.stapje_merge_metric_scores('{}'::jsonb, scores)
 where not deleted
   and metric_scores = '{}'::jsonb
   and scores <> '{}'::jsonb;

update public.user_settings
   set data = public.stapje_normalize_settings(data)
 where not (data ? 'activityTypes' and data ? 'metrics');

-- ---------------------------------------------------------------------------------------------
-- Oudere app-versies: die schrijven alleen de oude kolommen / instellingen zonder de nieuwe sleutels
-- ---------------------------------------------------------------------------------------------

create or replace function public.stapje_day_entries_from_legacy()
    returns trigger
    language plpgsql
    set search_path = ''
as $$
begin
    if new.deleted then
        new.activity_log := '[]'::jsonb;
        new.metric_scores := '{}'::jsonb;
        return new;
    end if;

    if tg_op = 'INSERT' then
        if new.activity_log = '[]'::jsonb and (cardinality(new.activities) > 0 or new.lab_work) then
            new.activity_log := public.stapje_merge_activity_log(
                '[]'::jsonb, new.activities, new.lab_work, new.lab_hours, new.lab_description);
        end if;
        if new.metric_scores = '{}'::jsonb and new.scores <> '{}'::jsonb then
            new.metric_scores := public.stapje_merge_metric_scores('{}'::jsonb, new.scores);
        end if;
        return new;
    end if;

    -- UPDATE: de nieuwe app wijzigt de nieuwe kolommen altijd mee. Zijn alleen de oude kolommen
    -- veranderd, dan komt de wijziging van een oudere versie en zetten we die om.
    if new.activity_log is not distinct from old.activity_log
       and (new.activities, new.lab_work, new.lab_hours, new.lab_description)
           is distinct from (old.activities, old.lab_work, old.lab_hours, old.lab_description) then
        new.activity_log := public.stapje_merge_activity_log(
            case when old.deleted then '[]'::jsonb else old.activity_log end,
            new.activities, new.lab_work, new.lab_hours, new.lab_description);
    end if;
    if new.metric_scores is not distinct from old.metric_scores
       and new.scores is distinct from old.scores then
        new.metric_scores := public.stapje_merge_metric_scores(
            case when old.deleted then '{}'::jsonb else old.metric_scores end, new.scores);
    end if;
    return new;
end
$$;

drop trigger if exists stapje_day_entries_from_legacy on public.day_entries;
create trigger stapje_day_entries_from_legacy
    before insert or update on public.day_entries
    for each row execute function public.stapje_day_entries_from_legacy();

-- Een oudere versie stuurt instellingen zonder metrics/activityTypes: die nemen we dan over van de
-- vorige versie van de rij. Activiteiten die die versie heeft toegevoegd of verwijderd verwerken we.
create or replace function public.stapje_user_settings_from_legacy()
    returns trigger
    language plpgsql
    set search_path = ''
as $$
declare
    types jsonb;
    names jsonb;
begin
    if tg_op = 'UPDATE' and not new.data ? 'metrics' and old.data ? 'metrics' then
        new.data := new.data || jsonb_build_object('metrics', old.data -> 'metrics');
    end if;

    if tg_op = 'UPDATE' and not new.data ? 'activityTypes' and old.data ? 'activityTypes' then
        types := old.data -> 'activityTypes';
        names := coalesce(new.data -> 'activities', '[]'::jsonb);
        new.data := new.data || jsonb_build_object('activityTypes',
            coalesce((
                select jsonb_agg(
                           case when t ->> 'id' = 'lab' then t
                                else t || jsonb_build_object('archived', not names ? (t ->> 'name')) end
                           order by ord)
                  from jsonb_array_elements(types) with ordinality as x(t, ord)
            ), '[]'::jsonb)
            || coalesce((
                select jsonb_agg(jsonb_build_object(
                           'id', public.stapje_legacy_activity_id(n), 'name', n, 'archived', false) order by ord)
                  from jsonb_array_elements_text(names) with ordinality as y(n, ord)
                 where not exists (select 1 from jsonb_array_elements(types) t where t ->> 'name' = n)
            ), '[]'::jsonb)
        );
    end if;

    new.data := public.stapje_normalize_settings(new.data);
    return new;
end
$$;

drop trigger if exists stapje_user_settings_from_legacy on public.user_settings;
create trigger stapje_user_settings_from_legacy
    before insert or update on public.user_settings
    for each row execute function public.stapje_user_settings_from_legacy();
