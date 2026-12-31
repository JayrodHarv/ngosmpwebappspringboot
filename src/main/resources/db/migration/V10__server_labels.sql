-- Only update the original built-in descriptions. Preserve operator edits.
UPDATE role SET description='Manage players and server roles, but not staff access'
WHERE name='MODERATOR' AND description='Manage players and community roles, but not staff access';
UPDATE post_type SET description='Server discussion'
WHERE slug='discussion' AND description='Community discussion';
UPDATE post_type SET description='Server votes'
WHERE slug='vote' AND description='Community votes';
