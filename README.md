# combinedBackendAssetYug

## AWS S3 file and image storage

Uploaded asset files, company-customer files, and asset images are stored in the
configured S3 bucket. MongoDB stores file metadata and S3 object keys/image URLs;
existing MongoDB file records remain downloadable.

Configure `AWS_REGION` and `AWS_S3_BUCKET` in the application environment.
`AWS_S3_PUBLIC_BASE_URL` is optional and can point to a CloudFront distribution;
otherwise images use the bucket's regional S3 URL. Configure bucket/CDN read
access for image URLs. File uploads, downloads, and deletes use the application's
AWS credentials, preferably an ECS task role with `s3:PutObject`,
`s3:GetObject`, and `s3:DeleteObject` access restricted to the configured bucket.
For ECS, set `TASK_ROLE_ARN` to a role with those permissions.

For local development, provide AWS credentials through the standard AWS SDK
credential chain (for example, an AWS profile or environment credentials). Do not
commit AWS access keys to the repository.
