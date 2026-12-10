-- Stapje: je eigen account verwijderen vanuit de app (Instellingen → Account verwijderen).
--
-- Verwijdert de ingelogde gebruiker uit auth.users. Door "on delete cascade" verdwijnen daarmee ook
-- alle rijen in day_entries en user_settings, en ruimt Supabase de sessies van die gebruiker op.
-- security definer: een gewone gebruiker mag zelf niet in auth.users schrijven. De functie kan
-- alleen de eigen account raken (auth.uid()) en is alleen aan te roepen door ingelogde gebruikers.

create or replace function public.delete_my_account()
    returns void
    language plpgsql
    security definer
    set search_path = ''
as $$
declare
    uid uuid := auth.uid();
begin
    if uid is null then
        raise exception 'Niet ingelogd' using errcode = '42501';
    end if;
    delete from auth.users where id = uid;
end
$$;

revoke all on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated;
