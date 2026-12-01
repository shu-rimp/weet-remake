-- =====================================================================
-- weet-remake V3: 결제 체험용 100원 클래스
--
-- 토스 카드 결제의 최소 금액이 100원이라(BELOW_MINIMUM_AMOUNT) 1원이 아닌 100원으로 둔다.
-- 체험 계정으로 결제 -> 환불 -> 다시 결제를 반복할 수 있게 정원을 넉넉히 잡는다.
-- 가장 나중에 넣으므로 목록(최신순)의 맨 앞에 보인다.
-- =====================================================================

INSERT INTO pt_class (trainer_id, type, title, description, count, amount, capacity, state)
SELECT m.id, 'COUNT', '[결제 체험] 1:1 PT 맛보기 1회',
       '토스페이먼츠 결제 흐름을 100원으로 체험해 보는 클래스예요. 테스트 결제라 실제로 돈이 나가지 않아요. 결제한 뒤 결제 내역에서 환불 요청까지 이어서 해볼 수 있어요.',
       1, 100, 999, 'RECRUITING'
FROM member m
JOIN trainer t ON t.member_id = m.id
WHERE m.email = 'trainer.kim@weet.dev';
