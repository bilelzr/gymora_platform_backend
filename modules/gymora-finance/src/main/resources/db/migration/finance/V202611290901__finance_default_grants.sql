-- Gyms created before this module existed: give their starting profiles the same finance
-- capabilities a new gym gets (see FinanceCapabilities.grants()). Profiles a gym created itself
-- are left alone. Safe to run on an empty database.
insert into access_profile_capability (profile_id, capability)
select p.id, g.capability
from access_profile p
join (values
        ('MANAGER', 'finance.cash.read'),
        ('MANAGER', 'finance.cash.close'),
        ('MANAGER', 'finance.closing.read'),
        ('MANAGER', 'finance.report.read'),
        ('MANAGER', 'finance.settings.manage'),
        ('RECEPTIONIST', 'finance.cash.read'),
        ('RECEPTIONIST', 'finance.cash.close')
     ) as g (default_key, capability)
  on g.default_key = p.default_key
on conflict do nothing;
