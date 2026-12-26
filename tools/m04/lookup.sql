\set id random(1, :hot)
SELECT note FROM m04_tracking WHERE id = :id;
