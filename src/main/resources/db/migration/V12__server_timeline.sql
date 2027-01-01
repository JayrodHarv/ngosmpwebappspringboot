INSERT INTO permission(name,description) VALUES ('WORLD_MANAGE','Create worlds and manage published world histories and banners');
INSERT INTO role_permission(role_id,permission_id,created_by)
SELECT r.role_id,p.permission_id,c.system_user_id FROM role r CROSS JOIN permission p CROSS JOIN system_config c
WHERE c.system_config_id=1 AND r.name='ADMIN' AND p.name='WORLD_MANAGE';
INSERT INTO post_type(name,slug,description,is_system,created_by)
SELECT 'WORLD','world','Server worlds',1,system_user_id FROM system_config WHERE system_config_id=1;

ALTER TABLE post
    ADD COLUMN world_id INT UNSIGNED NULL,
    ADD COLUMN event_date DATE NULL,
    ADD INDEX idx_world_posts(world_id,status),
    ADD CONSTRAINT fk_post_world FOREIGN KEY(world_id) REFERENCES post(post_id) ON DELETE SET NULL;

-- A swatch is free or belongs to exactly one world or community tag.
CREATE TABLE post_color (
    hex CHAR(7) PRIMARY KEY,
    world_id INT UNSIGNED UNIQUE,
    tag_id INT UNSIGNED UNIQUE,
    FOREIGN KEY(world_id) REFERENCES post(post_id),
    FOREIGN KEY(tag_id) REFERENCES tag(tag_id),
    CHECK(world_id IS NULL OR tag_id IS NULL)
);

CREATE TABLE world_period (
    world_id INT UNSIGNED NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE,
    estimated_start BOOLEAN NOT NULL,
    estimated_end BOOLEAN NOT NULL,
    PRIMARY KEY(world_id,start_date),
    FOREIGN KEY(world_id) REFERENCES post(post_id) ON DELETE CASCADE,
    CHECK(end_date IS NULL OR end_date >= start_date)
);

-- Historical reference data. No matching by user-supplied title, no changes to existing posts.
CREATE TEMPORARY TABLE timeline_import (
    code VARCHAR(50) PRIMARY KEY, title VARCHAR(100), description VARCHAR(255),
    color CHAR(7), started DATE, ended DATE, estimated BOOLEAN
);
INSERT INTO timeline_import VALUES
('swamp','Shrek''s Swamp','July 2019','#459985','2019-07-02','2019-07-19',1),
('beanos','Beanos','Summer 2019','#c4a1fc','2019-07-19',NULL,1),
('bedrock','No Go Outside Bedrock','Bedrock server, 2020','#48cdc8','2020-05-11','2020-08-31',1),
('serber','Mi Minecarf Serber','Autumn 2020','#f49ad9','2020-10-07','2020-11-20',0),
('spring21','SpringSMP 2021','Spring 2021','#67df9e','2021-02-27','2021-03-18',0),
('summer21','SummerSMP 2021','Summer 2021','#ffa568','2021-05-27','2021-06-27',0),
('fall21','FallSMP 2021','Autumn 2021','#ed883c','2021-09-11','2021-09-16',0),
('inside','No Go Inside','Autumn 2021','#979af5','2021-10-21','2021-11-03',0),
('summer22','SummerSMP 2022','Summer 2022','#ffd45c','2022-03-15','2022-07-23',0),
('fall22','FallSMP 2022','Autumn 2022','#ca9368','2022-09-30','2022-10-19',0),
('winter22','WinterSMP 2022','Winter 2022','#71c9fa','2022-12-14','2022-12-28',0),
('spring23','SpringSMP 2023','Cherry Tree Hill','#61c342','2023-02-26','2023-03-30',0),
('summer23','SummerSMP 2023','Summer 2023','#ff8276','2023-06-08','2023-07-13',0),
('fall23','FallSMP 2023','Cave Base with Bridge','#c96648','2023-10-04','2023-10-16',0),
('summer24','SummerSMP 2024','Summer 2024','#ffbf93','2024-05-09','2024-05-25',0),
('memorial','No Go Outside Memorial World','The Memorial World, revisited in 2025 and 2026.','#a6da70','2024-06-19','2024-11-26',0),
('grontburg','Grontburg','Winter 2024–25','#a6bddc','2024-12-24','2025-01-25',0),
('summer25','SummerSMP 2025','Fortnite Island','#ff94ac','2025-07-23','2025-07-28',0),
('legacy','1.12 World','January 2026','#649bff','2026-01-01','2026-01-03',1),
('fall26','FallSMP 2026','Island World','#965531','2026-08-08','2026-10-17',1);

INSERT INTO post(post_type_id,created_by,title,body,slug,status,published_at)
SELECT pt.post_type_id,c.system_user_id,i.title,i.description,CONCAT('ngo-history-',i.code),'PUBLISHED',i.started
FROM timeline_import i CROSS JOIN post_type pt CROSS JOIN system_config c
WHERE pt.slug='world' AND c.system_config_id=1 ORDER BY i.started;
INSERT INTO post_color(hex,world_id)
SELECT i.color,p.post_id FROM timeline_import i JOIN post p ON p.slug=CONCAT('ngo-history-',i.code);
INSERT INTO world_period
SELECT p.post_id,i.started,i.ended,i.estimated,1 FROM timeline_import i JOIN post p ON p.slug=CONCAT('ngo-history-',i.code);
INSERT INTO world_period
SELECT post_id,'2025-02-01','2025-12-31',1,1 FROM post WHERE slug='ngo-history-memorial'
UNION ALL SELECT post_id,'2026-01-18','2026-08-31',1,1 FROM post WHERE slug='ngo-history-memorial';
DROP TEMPORARY TABLE timeline_import;

-- Farthest-point sampling of sRGB (step 10, OKLab L .34–.925), starting with
-- the 20 historical colors. Stop at a minimum pairwise OKLab distance of .05.
INSERT INTO post_color(hex) VALUES
('#0000b4'),('#a000be'),('#004600'),('#640a46'),('#fa28fa'),('#285a82'),('#3c50fa'),('#fa0082'),('#147800'),('#8c64a0'),
('#aa005a'),('#00fa00'),('#5a00a0'),('#c8f0e6'),('#aa5afa'),('#643200'),('#8c8200'),('#0082be'),('#d26eaa'),('#d2fa00'),
('#fa000a'),('#0aa000'),('#323264'),('#8200fa'),('#6e3c78'),('#00fafa'),('#465a3c'),('#968ca0'),('#960000'),('#d232be'),
('#6e46be'),('#0000fa'),('#fad2fa'),('#beaa00'),('#0a46be'),('#c8001e'),('#6e6ee6'),('#5000dc'),('#8cb482'),('#6e6e6e'),
('#dc6ef0'),('#be4682'),('#00aad2'),('#befaa0'),('#144646'),('#c800fa'),('#007864'),('#b4d2b4'),('#8c0082'),('#fa50be'),
('#64fa82'),('#00b478'),('#823c46'),('#a078d2'),('#c896b4'),('#f05a6e'),('#0082fa'),('#646e28'),('#463c96'),('#3264c8'),
('#d2be6e'),('#fa5a00'),('#50146e'),('#503c46'),('#468c46'),('#00dc14'),('#82a000'),('#a06e78'),('#d2b4aa'),('#b41496'),
('#00328c'),('#968c64'),('#aa50be'),('#be8200'),('#7800c8'),('#82aab4'),('#6e0a14'),('#dc285a'),('#96506e'),('#6e8cc8'),
('#645a8c'),('#a0e600'),('#aadcfa'),('#f0e6aa'),('#be4600'),('#d2befa'),('#dcdc00'),('#8cf0c8'),('#fab400'),('#285a00'),
('#8c3ca0'),('#3c828c'),('#821e5a'),('#3c00b4'),('#3c3c14'),('#28b4aa'),('#8250fa'),('#a032e6'),('#6e5000'),('#fa78be'),
('#fab4c8'),('#c87882'),('#e6d2c8'),('#64505a'),('#fa82fa'),('#a06e28'),('#00e678'),('#fa00c8'),('#b482fa'),('#a0c800'),
('#46b4fa'),('#d20082'),('#46c896'),('#b44650'),('#646eb4'),('#643ce6'),('#00fabe'),('#0a4678'),('#3c1e8c'),('#648264'),
('#78a064'),('#3c6e96'),('#00e6d2'),('#963278'),('#6e0082'),('#8c3c00'),('#dc46a0'),('#1496e6'),('#1e1ed2'),('#006464'),
('#c882d2'),('#5a96aa'),('#aaa05a'),('#c85a6e'),('#787896'),('#46466e'),('#aa2800'),('#be64dc'),('#96beb4'),('#8282fa'),
('#dc46e6'),('#8c50d2'),('#00dcfa'),('#b4aa8c'),('#aa78aa'),('#e6a028'),('#82dcdc'),('#e682a0'),('#dc463c'),('#32b400'),
('#6e28a0'),('#d2be00'),('#d2dc82'),('#8caadc'),('#be00c8'),('#e6f064'),('#dc6e00'),('#8cc878'),('#fab4fa'),('#6e283c'),
('#502850'),('#0a5aaa'),('#5050aa'),('#96003c'),('#3c28fa'),('#008c00'),('#d2aad2'),('#fa285a'),('#5032be'),('#32bedc'),
('#fa5096'),('#a03246'),('#006e3c'),('#644632'),('#be5aaa'),('#50a046'),('#8cb446'),('#fa5af0'),('#5a5adc'),('#b4f064'),
('#825a5a'),('#8cf0fa'),('#00d278'),('#8c7864'),('#dc785a'),('#008c6e'),('#be1e50'),('#a08cc8'),('#6e6446'),('#5082dc'),
('#e6a08c'),('#506464'),('#005a3c'),('#dc5ac8'),('#b4aab4'),('#82a08c'),('#0046e6'),('#c8c8dc'),('#b48c82'),('#e600a0'),
('#aab4fa'),('#788c82'),('#00c800'),('#503278'),('#32505a'),('#0a3c5a'),('#82508c'),('#8278be'),('#78dc46'),('#aa9600'),
('#785ab4'),('#be46e6'),('#64a0dc'),('#6e1464'),('#a05096'),('#dc8cf0'),('#82fa1e'),('#2832aa'),('#8c32c8'),('#b42878'),
('#82d2b4'),('#82f0a0'),('#6400fa'),('#aa6450'),('#be3ca0'),('#c8aa64'),('#b4648c'),('#dcd2a0'),('#00a06e'),('#dc00dc'),
('#505000'),('#bee6b4'),('#5a2828'),('#c89628'),('#be6400'),('#b4a0dc'),('#3c6ee6'),('#b47864'),('#788c50'),('#9664c8'),
('#966ef0'),('#d28c8c'),('#bebe96'),('#82783c'),('#64325a'),('#1e4696'),('#0096be'),('#dc5a8c'),('#aa32b4'),('#dcdcf0'),
('#50f050'),('#4646d2'),('#466414'),('#826414'),('#008246'),('#820a28'),('#826482'),('#b4be5a'),('#bed228'),('#8200aa'),
('#a0dca0'),('#e6c850'),('#6e4696'),('#fa463c'),('#5082aa'),('#5a00be'),('#50b450'),('#fa6e8c'),('#78321e'),('#fa6edc'),
('#dc1e00'),('#aa0028'),('#9614a0'),('#e6a0fa');

-- Match existing tags to free swatches without changing tags or post links.
UPDATE post_color c
JOIN (SELECT hex, ROW_NUMBER() OVER (ORDER BY CRC32(hex),hex) n FROM post_color WHERE world_id IS NULL) slots USING(hex)
JOIN (SELECT t.tag_id, ROW_NUMBER() OVER (ORDER BY t.tag_id) n FROM tag t
      JOIN tag_type tt USING(tag_type_id) WHERE tt.name='Community' AND EXISTS (
          SELECT 1 FROM post_tag pt JOIN post p USING(post_id)
          WHERE pt.tag_id=t.tag_id AND p.status IN ('DRAFT','PUBLISHED')
      )) existing ON existing.n=slots.n
SET c.tag_id=existing.tag_id;
