-- 题库种子数据（本地演示 / 首次部署初始化用）
-- 依赖 schema.sql 已创建的 6 个知识点：1 极限、2 导数、3 积分、4 换元法、5 分部积分、6 洛必达法则
-- 幂等策略：先清空题库与关联表再重建，content_hash 按题干重算

SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';
-- 必须显式声明连接字符集：容器初始化时 mysql 客户端默认按 latin1 解析本文件，
-- 中文会被双重编码成 "è®¡ç®..." 之类的乱码写进库。
SET NAMES utf8mb4;

DELETE FROM question_kp;
DELETE FROM question;

INSERT INTO question (id, type, content, options, answer, analysis, difficulty, content_hash) VALUES
(1, 1, '求极限 $\lim_{x\to 0}\frac{\sin x}{x}$ 的值', JSON_ARRAY('A. 0', 'B. 1', 'C. $\infty$', 'D. 不存在'), 'B', '重要极限：$\lim_{x\to0}\frac{\sin x}{x}=1$，可用夹逼定理或洛必达法则证明。', 1, SHA2('seed-1', 256)),
(2, 2, '计算 $\lim_{x\to\infty}\left(1+\frac{1}{x}\right)^{x}$', NULL, 'e', '这是自然常数 $e$ 的定义式，属于 $1^{\infty}$ 型极限。', 2, SHA2('seed-2', 256)),
(3, 3, '计算 $\lim_{x\to 0}\frac{\tan x-\sin x}{x^{3}}$', NULL, '$\frac{1}{2}$', '先通分：$\tan x-\sin x=\sin x\left(\frac{1}{\cos x}-1\right)=\frac{\sin x(1-\cos x)}{\cos x}$，再用 $\sin x\sim x$、$1-\cos x\sim\frac{x^{2}}{2}$。', 3, SHA2('seed-3', 256)),
(4, 1, '下列极限中，不能直接使用洛必达法则的是', JSON_ARRAY('A. $\lim_{x\to0}\frac{\sin x}{x}$', 'B. $\lim_{x\to\infty}\frac{\ln x}{x}$', 'C. $\lim_{x\to0}\frac{x^{2}\sin(1/x)}{\sin x}$', 'D. $\lim_{x\to0}\frac{e^{x}-1}{x}$'), 'C', '洛必达要求分子分母同时趋于 0 或 $\infty$ 且导数之比的极限存在。C 中 $x^{2}\sin(1/x)$ 求导后极限不存在，法则失效，应改用夹逼：原式 $=0$。', 3, SHA2('seed-4', 256)),
(5, 2, '计算 $\lim_{x\to 0}\frac{e^{x}-1-x}{x^{2}}$', NULL, '$\frac{1}{2}$', '属于 $\frac{0}{0}$ 型，连续两次洛必达：分子二阶导为 $e^{x}$，得 $\frac{1}{2}$。', 2, SHA2('seed-5', 256)),
(6, 1, '函数 $f(x)=x^{3}$ 在 $x=1$ 处的导数为', JSON_ARRAY('A. 1', 'B. 2', 'C. 3', 'D. 4'), 'C', '$f''(x)=3x^{2}$，代入 $x=1$ 得 3。', 1, SHA2('seed-6', 256)),
(7, 2, '求 $y=\ln x$ 的导数', NULL, '$\frac{1}{x}$', '基本求导公式，定义域 $x>0$。', 1, SHA2('seed-7', 256)),
(8, 3, '求 $y=x^{x}\ (x>0)$ 的导数', NULL, '$x^{x}(\ln x+1)$', '取对数：$\ln y=x\ln x$，两边求导得 $\frac{y''}{y}=\ln x+1$，故 $y''=x^{x}(\ln x+1)$。', 3, SHA2('seed-8', 256)),
(9, 1, '函数在某点可导是该点连续的', JSON_ARRAY('A. 充分不必要条件', 'B. 必要不充分条件', 'C. 充要条件', 'D. 既不充分也不必要条件'), 'A', '可导必连续，连续不一定可导，例如 $y=|x|$ 在 $x=0$ 处连续但不可导。', 2, SHA2('seed-9', 256)),
(10, 1, '计算不定积分 $\int x^{2}\,dx$', JSON_ARRAY('A. $x^{3}+C$', 'B. $\frac{x^{3}}{3}+C$', 'C. $2x+C$', 'D. $3x^{2}+C$'), 'B', '幂函数积分公式：$\int x^{n}dx=\frac{x^{n+1}}{n+1}+C$。', 1, SHA2('seed-10', 256)),
(11, 2, '计算定积分 $\int_{0}^{1} x\,dx$', NULL, '$\frac{1}{2}$', '原函数为 $\frac{x^{2}}{2}$，代入上下限得 $\frac{1}{2}$。', 1, SHA2('seed-11', 256)),
(12, 3, '计算 $\int \frac{1}{x}\,dx$', NULL, '$\ln|x|+C$', '注意加绝对值，因为 $x$ 可能为负。', 2, SHA2('seed-12', 256)),
(13, 2, '计算 $\int 2x\cos(x^{2})\,dx$', NULL, '$\sin(x^{2})+C$', '令 $u=x^{2}$，则 $du=2x\,dx$，原式化为 $\int\cos u\,du=\sin u+C$。', 2, SHA2('seed-13', 256)),
(14, 1, '计算 $\int e^{2x}\,dx$', JSON_ARRAY('A. $e^{2x}+C$', 'B. $2e^{2x}+C$', 'C. $\frac{1}{2}e^{2x}+C$', 'D. $\frac{1}{2}e^{x}+C$'), 'C', '令 $u=2x$ 换元，$dx=\frac{du}{2}$，结果为 $\frac{1}{2}e^{2x}+C$。', 2, SHA2('seed-14', 256)),
(15, 3, '计算 $\int x e^{x}\,dx$', NULL, '$(x-1)e^{x}+C$', '分部积分：取 $u=x$、$dv=e^{x}dx$，得 $xe^{x}-\int e^{x}dx=(x-1)e^{x}+C$。', 3, SHA2('seed-15', 256)),
(16, 2, '计算 $\int \ln x\,dx$', NULL, '$x\ln x-x+C$', '取 $u=\ln x$、$dv=dx$，得 $x\ln x-\int x\cdot\frac{1}{x}dx=x\ln x-x+C$。', 3, SHA2('seed-16', 256)),
(17, 1, '分部积分公式为', JSON_ARRAY('A. $\int u\,dv=uv-\int v\,du$', 'B. $\int u\,dv=uv+\int v\,du$', 'C. $\int u\,dv=u\int v\,du$', 'D. $\int u\,dv=\int v\,du$'), 'A', '由乘积求导法则 $(uv)''=u''v+uv''$ 两边积分移项即得。', 1, SHA2('seed-17', 256)),
(18, 3, '计算 $\int_{0}^{\pi} x\sin x\,dx$', NULL, '$\pi$', '分部积分：取 $u=x$、$dv=\sin x\,dx$，得 $[-x\cos x]_{0}^{\pi}+\int_{0}^{\pi}\cos x\,dx=\pi+0=\pi$。', 3, SHA2('seed-18', 256));

INSERT INTO question_kp (question_id, kp_id) VALUES
(1, 1), (2, 1), (3, 1),
(4, 6), (5, 6),
(6, 2), (7, 2), (8, 2), (9, 2),
(10, 3), (11, 3), (12, 3),
(13, 4), (14, 4),
(15, 5), (16, 5),
(17, 5), (18, 3);

UPDATE question SET content_hash = SHA2(content, 256);

COMMIT;
