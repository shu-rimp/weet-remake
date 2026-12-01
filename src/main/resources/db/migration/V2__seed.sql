-- =====================================================================
-- weet-remake V2: 시연용 시드 데이터
--
-- 클래스 등록 화면은 1주 MVP 범위 밖이라, 트레이너와 클래스는 여기서 넣는다.
-- 체험 계정: demo@weet.dev / weet1234!   (트레이너 계정도 같은 비밀번호)
-- password 컬럼은 BCryptPasswordEncoder로 만든 해시
-- =====================================================================

INSERT INTO member (email, name, nickname, role, password) VALUES
    ('demo@weet.dev',       '체험회원', '체험회원', 'MEMBER',  '$2a$10$jl8ZdHQq6WSITWPuUtKSHOLSuDN.e0/FTOvXq/Nv3sJoNEhvNF6Pm'),
    ('trainer.kim@weet.dev', '김하늘',  NULL,      'TRAINER', '$2a$10$jl8ZdHQq6WSITWPuUtKSHOLSuDN.e0/FTOvXq/Nv3sJoNEhvNF6Pm'),
    ('trainer.lee@weet.dev', '이도윤',  NULL,      'TRAINER', '$2a$10$jl8ZdHQq6WSITWPuUtKSHOLSuDN.e0/FTOvXq/Nv3sJoNEhvNF6Pm');

INSERT INTO trainer (member_id, intro, career)
SELECT id, '체형 교정과 통증 관리를 중심으로 1:1 수업을 합니다.', '생활체육지도사 2급 / 재활 PT 6년'
FROM member WHERE email = 'trainer.kim@weet.dev';

INSERT INTO trainer (member_id, intro, career)
SELECT id, '처음 운동하는 분들이 꾸준히 할 수 있게 돕는 그룹 수업을 합니다.', '전 피트니스 센터 수석 트레이너 / 바디프로필 코칭 200명+'
FROM member WHERE email = 'trainer.lee@weet.dev';

-- 횟수제(COUNT): count 필수 / 기간제(PERIOD): start_date, end_date 필수
-- ord: 목록(최신순)에 보일 순서. 큰 ord부터 넣어서 ord 1이 가장 최근 id를 받는다
INSERT INTO pt_class (trainer_id, type, title, description, start_date, end_date, count, amount, capacity, state)
SELECT m.id, c.type, c.title, c.description, c.start_date, c.end_date, c.count, c.amount, c.capacity, c.state
FROM (VALUES
    (1, 'trainer.kim@weet.dev', 'COUNT',  '1:1 체형 교정 PT 10회',
        '거북목, 라운드 숄더, 골반 틀어짐을 평가하고 교정 운동을 처방합니다. 매 회차 자세 사진으로 변화를 기록해요.',
        NULL::date, NULL::date, 10, 550000, 5, 'RECRUITING'),
    (2, 'trainer.kim@weet.dev', 'COUNT',  '프리미엄 1:1 PT 30회',
        '식단 피드백과 주 3회 수업을 포함한 3개월 집중 과정입니다. 한 번에 한 분만 받습니다.',
        NULL, NULL, 30, 1800000, 1, 'RECRUITING'),
    (3, 'trainer.kim@weet.dev', 'COUNT',  '주말 러닝 코칭 4회',
        '한강에서 진행하는 러닝 자세 교정 수업입니다. 10km 완주를 목표로 해요.',
        NULL, NULL, 4, 120000, 10, 'RECRUITING'),
    (4, 'trainer.lee@weet.dev', 'PERIOD', '4주 바디프로필 챌린지',
        '촬영일을 정하고 4주 동안 운동과 식단을 함께 관리합니다. 매주 인바디 측정을 해요.',
        DATE '2027-01-04', DATE '2027-01-31', NULL, 390000, 12, 'RECRUITING'),
    (5, 'trainer.lee@weet.dev', 'PERIOD', '8주 근력 기초반 (그룹)',
        '스쿼트, 데드리프트, 벤치프레스 3대 운동의 기본 자세부터 배우는 6인 이하 소그룹 수업입니다.',
        DATE '2027-01-11', DATE '2027-03-07', NULL, 280000, 20, 'RECRUITING'),
    (6, 'trainer.lee@weet.dev', 'PERIOD', '12월 연말 홈트 챌린지',
        '집에서 매일 20분, 4주 동안 함께하는 온라인 홈트레이닝입니다.',
        DATE '2026-12-01', DATE '2026-12-28', NULL, 150000, 15, 'CLOSED')
) AS c(ord, trainer_email, type, title, description, start_date, end_date, count, amount, capacity, state)
JOIN member m ON m.email = c.trainer_email
ORDER BY c.ord DESC;

INSERT INTO coupon (name, description, discount_percent, discount_amount, minimum_order_amount, maximum_discount_amount, start_date, end_date) VALUES
    ('웰컴 쿠폰 5,000원',        '가입하신 분 누구나 쓸 수 있는 쿠폰이에요.',             NULL, 5000,  NULL,   NULL,  NULL,             NULL),
    ('첫 PT 20,000원 할인',      '30만 원 이상 클래스에 쓸 수 있어요.',                   NULL, 20000, 300000, NULL,  NULL,             NULL),
    ('연말 10% 할인',            '10만 원 이상 결제 시 최대 3만 원까지 할인돼요.',        10,   NULL,  100000, 30000, DATE '2026-12-01', DATE '2026-12-31');
