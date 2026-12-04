-- The cabinet writes this date as 'yyyy-MM-dd HH:mm:ss.f' (21 characters), which did not fit the 19 of V1000_105.
ALTER TABLE mai2_circle_member MODIFY COLUMN last_map_bonus_date VARCHAR(32) NOT NULL DEFAULT '';
