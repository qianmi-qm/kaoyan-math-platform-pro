-- 题库扩充：每种题型 5 道（单选/填空/大题）+ 考研仿真题 5 道
-- 与 seed.sql 独立，使用 id 100+ 且 INSERT IGNORE，可重复执行，不会清空用户做题记录

SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';
-- 显式声明连接字符集，避免 mysql 客户端按 latin1 解析导致中文乱码
SET NAMES utf8mb4;

INSERT IGNORE INTO question (id, type, content, options, answer, analysis, difficulty, content_hash) VALUES
-- ===== 单选（5 道）=====
(101, 1, '当 $x\to 0$ 时，$\frac{1-\cos x}{x^{2}}$ 的极限为', JSON_ARRAY('A. $0$', 'B. $\frac{1}{2}$', 'C. $1$', 'D. 不存在'), 'B', '$\cos x=1-\frac{x^{2}}{2}+o(x^{2})$，故 $1-\cos x\sim\frac{x^{2}}{2}$，原式 $=\frac{1}{2}$。', 1, SHA2('extra-101', 256)),
(102, 1, '设 $f(x)=|x|$，则 $f(x)$ 在 $x=0$ 处', JSON_ARRAY('A. 可导且 $f''(0)=0$', 'B. 连续但不可导', 'C. 不连续', 'D. 左导数等于右导数'), 'B', '左导数 $-1$、右导数 $1$，二者不等，故不可导；但 $f$ 在 $x=0$ 处连续。', 2, SHA2('extra-102', 256)),
(103, 1, '$\int_{-1}^{1} x^{3}\cos x\,dx$ 的值为', JSON_ARRAY('A. $0$', 'B. $1$', 'C. $2$', 'D. $\pi$'), 'A', '$x^{3}\cos x$ 是奇函数，奇函数在对称区间上的积分为 $0$。', 2, SHA2('extra-103', 256)),
(104, 1, '$\lim_{x\to+\infty}\left(\sqrt{x^{2}+x}-x\right)$ 等于', JSON_ARRAY('A. $0$', 'B. $\frac{1}{2}$', 'C. $1$', 'D. $+\infty$'), 'B', '有理化：$\sqrt{x^{2}+x}-x=\frac{x}{\sqrt{x^{2}+x}+x}$，分子分母同除 $x$ 得 $\frac{1}{2}$。', 2, SHA2('extra-104', 256)),
(105, 1, '函数 $y=x^{3}-3x$ 的极大值点为', JSON_ARRAY('A. $x=-1$', 'B. $x=1$', 'C. $x=0$', 'D. 无极值点'), 'A', '$y''=3x^{2}-3=0$ 得 $x=\pm1$；$y''=6x$，在 $x=-1$ 处 $y''=-6<0$，为极大值点。', 2, SHA2('extra-105', 256)),

-- ===== 填空（5 道）=====
(106, 2, '计算 $\lim_{x\to 0}(1+2x)^{\frac{1}{x}}$', NULL, '$e^{2}$', '属于 $1^{\infty}$ 型。$\ln$ 后得 $\frac{\ln(1+2x)}{x}\to 2$，故原式 $=e^{2}$；也可直接用 $\lim(1+t)^{\frac{1}{t}}=e$，令 $t=2x$。', 2, SHA2('extra-106', 256)),
(107, 2, '设 $y=e^{\sin x}$，求 $y''$', NULL, '$e^{\sin x}\cos x$', '复合函数求导：外层 $e^{u}$ 不变，内层 $\sin x$ 求导得 $\cos x$。', 2, SHA2('extra-107', 256)),
(108, 2, '计算 $\int_{0}^{\frac{\pi}{2}}\sin x\,dx$', NULL, '$1$', '原函数为 $-\cos x$，代入上下限：$-\cos\frac{\pi}{2}-(-\cos 0)=0+1=1$。', 1, SHA2('extra-108', 256)),
(109, 2, '曲线 $y=x^{2}$ 在点 $(1,1)$ 处的切线方程为', NULL, '$y=2x-1$', '$y''=2x$，在 $x=1$ 处斜率为 $2$，点斜式：$y-1=2(x-1)$，即 $y=2x-1$。', 2, SHA2('extra-109', 256)),
(110, 2, '计算不定积分 $\int\frac{1}{1+x^{2}}\,dx$', NULL, '$\arctan x+C$', '基本积分公式：$\int\frac{dx}{1+x^{2}}=\arctan x+C$。', 1, SHA2('extra-110', 256)),

-- ===== 大题（5 道）=====
(111, 3, '求极限 $\lim_{x\to 0}\frac{\ln(1+x)-x}{x^{2}}$', NULL, '$-\frac{1}{2}$', '泰勒展开：$\ln(1+x)=x-\frac{x^{2}}{2}+o(x^{2})$，故原式 $=\frac{-\frac{x^{2}}{2}+o(x^{2})}{x^{2}}=-\frac{1}{2}$。用两次洛必达也可得到同样结果。', 3, SHA2('extra-111', 256)),
(112, 3, '计算不定积分 $\int x\ln x\,dx$', NULL, '$\frac{x^{2}}{2}\ln x-\frac{x^{2}}{4}+C$', '分部积分：取 $u=\ln x$、$dv=x\,dx$，则 $du=\frac{1}{x}dx$、$v=\frac{x^{2}}{2}$，得 $\frac{x^{2}}{2}\ln x-\int\frac{x}{2}dx=\frac{x^{2}}{2}\ln x-\frac{x^{2}}{4}+C$。', 3, SHA2('extra-112', 256)),
(113, 3, '求函数 $y=x^{3}-3x^{2}+2$ 的单调区间与极值', NULL, '增区间 $(-\infty,0)$ 与 $(2,+\infty)$，减区间 $(0,2)$；极大值 $y(0)=2$，极小值 $y(2)=-2$', '$y''=3x^{2}-6x=3x(x-2)$。$x<0$ 时 $y''>0$ 单调递增，$0<x<2$ 时 $y''<0$ 单调递减，$x>2$ 时 $y''>0$ 单调递增，故极大值 $f(0)=2$、极小值 $f(2)=-2$。', 3, SHA2('extra-113', 256)),
(114, 3, '计算定积分 $\int_{1}^{e}\frac{\ln x}{x}\,dx$', NULL, '$\frac{1}{2}$', '令 $u=\ln x$，$du=\frac{dx}{x}$，换元后为 $\int_{0}^{1}u\,du=\frac{1}{2}$。或直接凑微分 $\frac{\ln x}{x}dx=\ln x\,d(\ln x)$。', 2, SHA2('extra-114', 256)),
(115, 3, '设 $y=y(x)$ 由方程 $x^{2}+y^{2}=1$ 确定，求 $\frac{dy}{dx}$', NULL, '$-\frac{x}{y}\ (y\neq 0)$', '隐函数求导：两边对 $x$ 求导得 $2x+2y\cdot y''=0$，故 $y''=-\frac{x}{y}$。', 2, SHA2('extra-115', 256)),

-- ===== 考研仿真题（5 道，难度均为 3）=====
(116, 1, '设 $f(x)$ 在 $x=0$ 处可导且 $f(0)=0$，则 $\lim_{x\to 0}\frac{f(x)}{x}$ 等于', JSON_ARRAY('A. $f(0)$', 'B. $f''(0)$', 'C. $0$', 'D. 不一定存在'), 'B', '由导数定义：$f''(0)=\lim_{x\to0}\frac{f(x)-f(0)}{x-0}=\lim_{x\to0}\frac{f(x)}{x}$，这正是导数定义式，故极限存在且等于 $f''(0)$。', 3, SHA2('extra-116', 256)),
(117, 2, '计算 $\lim_{x\to 0}\left(\frac{1}{x^{2}}-\frac{1}{\sin^{2}x}\right)$', NULL, '$-\frac{1}{3}$', '通分后对分母等价替换：$\sin x=x-\frac{x^{3}}{6}+o(x^{3})$，则 $\sin^{2}x=x^{2}\left(1-\frac{x^{2}}{3}\right)+o(x^{4})$，$\frac{1}{\sin^{2}x}=\frac{1}{x^{2}}+\frac{1}{3}+o(1)$，故原式 $=-\frac{1}{3}$。', 3, SHA2('extra-117', 256)),
(118, 3, '计算定积分 $\int_{0}^{\frac{\pi}{4}}x\sec^{2}x\,dx$', NULL, '$\frac{\pi}{4}-\frac{\ln 2}{2}$', '分部积分：取 $u=x$、$dv=\sec^{2}x\,dx$，$v=\tan x$，得 $[x\tan x]_{0}^{\frac{\pi}{4}}-\int_{0}^{\frac{\pi}{4}}\tan x\,dx=\frac{\pi}{4}+\left[\ln|\cos x|\right]_{0}^{\frac{\pi}{4}}=\frac{\pi}{4}-\frac{\ln 2}{2}$。', 3, SHA2('extra-118', 256)),
(119, 3, '求 $f(x)=x\ln x$ 在区间 $\left[1,e\right]$ 上的最大值与最小值', NULL, '最小值 $0$（$x=1$），最大值 $e$（$x=e$）', '$f''(x)=\ln x+1$，当 $x\in[1,e]$ 时 $\ln x+1>0$，故 $f$ 单调递增；最小值 $f(1)=0$，最大值 $f(e)=e\ln e=e$。', 3, SHA2('extra-119', 256)),
(120, 2, '曲线 $y=x^{2}$ 与直线 $y=x$ 所围成图形的面积为', NULL, '$\frac{1}{6}$', '两条线交于 $x=0$ 与 $x=1$，且在 $(0,1)$ 上 $x\geq x^{2}$，故面积 $=\int_{0}^{1}(x-x^{2})dx=\frac{1}{2}-\frac{1}{3}=\frac{1}{6}$。', 3, SHA2('extra-120', 256));

INSERT IGNORE INTO question_kp (question_id, kp_id) VALUES
(101, 1), (102, 2), (103, 3), (104, 1), (105, 2),
(106, 1), (107, 2), (108, 3), (109, 2), (110, 3),
(111, 6), (112, 5), (113, 2), (114, 4), (115, 2),
(116, 2), (117, 1), (118, 5), (119, 2), (120, 3);

UPDATE question SET content_hash = SHA2(content, 256) WHERE id >= 100;

COMMIT;
