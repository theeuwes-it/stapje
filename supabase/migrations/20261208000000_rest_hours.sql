-- Stapje: uren overdag gelegen of geslapen (rust) per dag.
alter table public.day_entries
    add column if not exists rest_hours double precision not null default 0;
