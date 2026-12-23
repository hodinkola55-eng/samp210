#include "main.h"
#include "game/game.h"
#include <cmath>

void CQuaternion::SetFromMatrix(RwMatrix* mat)
{
	w = sqrt( std::max( (float)0, 1.0f + mat->right.x + mat->up.y + mat->at.z ) ) * 0.5f;
	x = sqrt( std::max( (float)0, 1.0f + mat->right.x - mat->up.y - mat->at.z ) ) * 0.5f;
	y = sqrt( std::max( (float)0, 1.0f - mat->right.x + mat->up.y - mat->at.z ) ) * 0.5f;
	z = sqrt( std::max( (float)0, 1.0f - mat->right.x - mat->up.y + mat->at.z ) ) * 0.5f;

	x = copysignf(x, mat->at.y - mat->up.z);
	y = copysignf(y, mat->right.z - mat->at.x);
	z = copysignf(z, mat->up.x - mat->right.y);
}

void CQuaternion::GetMatrix(RwMatrix* mat)
{
	if(!mat) return;

	float sqw = w * w;
	float sqx = x * x;
	float sqy = y * y;
	float sqz = z * z;

	mat->right.x = ( sqx - sqy - sqz + sqw);
	mat->up.y = (-sqx + sqy - sqz + sqw);
	mat->at.z = (-sqx - sqy + sqz + sqw);

	float tmp1 = x * y;
	float tmp2 = z * w;
	mat->up.x = 2.0f * (tmp1 + tmp2);
	mat->right.y = 2.0f * (tmp1 - tmp2);

	tmp1 = x * z;
	tmp2 = y * w;
	mat->at.x = 2.0f * (tmp1 - tmp2);
	mat->right.z = 2.0f * (tmp1 + tmp2);

	tmp1 = y * z;
	tmp2 = x * w;
	mat->at.y = 2.0f * (tmp1 + tmp2);
	mat->up.z = 2.0f * (tmp1 - tmp2);
}

void CQuaternion::Normalize()
{
	double n = sqrt(x * x + y * y + z * z + w * w);
	if (n < 1e-6 || !std::isfinite(n)) {
		x = 0.0f; y = 0.0f; z = 0.0f; w = 1.0f;
		return;
	}
	w = static_cast<float>(w / n);
	x = static_cast<float>(x / n);
	y = static_cast<float>(y / n);
	z = static_cast<float>(z / n);
}

#define SLERP_DELTA 0.1
void CQuaternion::Slerp(CQuaternion *pQ1, CQuaternion *pQ2, float t)
{
	if(!pQ1 || !pQ2) return;
	if(t < 0.0f) t = 0.0f;
	if(t > 1.0f) t = 1.0f;

	float p1[4];
	double omega, cosom, sinom, scale0, scale1;
	cosom = pQ1->x * pQ2->x + pQ1->y * pQ2->y + pQ1->z * pQ2->z + pQ1->w * pQ2->w;

	if(cosom < 0.0)
	{
		cosom = -cosom;
		p1[0] = -pQ2->x;  p1[1] = -pQ2->y;
		p1[2] = -pQ2->z;  p1[3] = -pQ2->w;
	}
	else
	{
		p1[0] = pQ2->x;   p1[1] = pQ2->y;
		p1[2] = pQ2->z;   p1[3] = pQ2->w;
	}

	if (cosom > 1.0) cosom = 1.0;

	if((1.0 - cosom) > SLERP_DELTA)
	{
		omega = acos(cosom);
		sinom = sin(omega);
		if (fabs(sinom) < 1e-5) {
			scale0 = 1.0 - t;
			scale1 = t;
		} else {
			scale0 = sin((1.0 - t) * omega) / sinom;
			scale1 = sin(t * omega) / sinom;
		}
	}
	else
	{
		scale0 = 1.0 - t;
		scale1 = t;
	}
	Set(static_cast<float>(scale0 * pQ1->x + scale1 * p1[0]),
		static_cast<float>(scale0 * pQ1->y + scale1 * p1[1]),
		static_cast<float>(scale0 * pQ1->z + scale1 * p1[2]),
		static_cast<float>(scale0 * pQ1->w + scale1 * p1[3]));
}
