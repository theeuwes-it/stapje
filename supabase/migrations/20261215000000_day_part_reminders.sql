-- Herinneringen per dagdeel.
--
-- In user_settings.data komt de sleutel "dayPartReminders" erbij, bijv.
--   {"OCHTEND": {"enabled": true, "hour": 12, "minute": 0}, "MIDDAG": {...}, "AVOND": {...}}
-- De app vult die zelf aan als hij ontbreekt (Settings.normalized()), dus bestaande rijen hoeven niet
-- te worden omgezet.
--
-- Oudere app-versies kennen alleen reminderHour/reminderMinute en sturen de nieuwe sleutel niet mee.
-- Dan nemen we hem over van de vorige versie van de rij, met het tijdstip van die oudere versie als
-- tijdstip voor de middag (de app houdt die twee ook gelijk).

create or replace function public.stapje_user_settings_keep_reminders()
    returns trigger
    language plpgsql
    set search_path = ''
as $$
declare
    reminders jsonb;
begin
    if tg_op = 'UPDATE' and not new.data ? 'dayPartReminders' and old.data ? 'dayPartReminders' then
        reminders := old.data -> 'dayPartReminders';
        reminders := jsonb_set(
            reminders,
            '{MIDDAG}',
            coalesce(reminders -> 'MIDDAG', '{"enabled": true}'::jsonb)
                || jsonb_build_object(
                       'hour', coalesce(new.data -> 'reminderHour', reminders -> 'MIDDAG' -> 'hour', '17'::jsonb),
                       'minute', coalesce(new.data -> 'reminderMinute', reminders -> 'MIDDAG' -> 'minute', '0'::jsonb))
        );
        new.data := new.data || jsonb_build_object('dayPartReminders', reminders);
    end if;
    return new;
end
$$;

drop trigger if exists stapje_user_settings_keep_reminders on public.user_settings;
create trigger stapje_user_settings_keep_reminders
    before insert or update on public.user_settings
    for each row execute function public.stapje_user_settings_keep_reminders();
