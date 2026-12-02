import importlib.util
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
import sepay_sandbox as setup


class SePaySetupTest(unittest.TestCase):
    def config(self,directory,extra=''):
        file=Path(directory)/'private.env'
        file.write_text('SEPAY_ENABLED=true\nSEPAY_API_TOKEN=test-token-private\nSEPAY_WEBHOOK_SECRET=test-hmac-private\nSEPAY_WEBHOOK_ID=00000000-0000-0000-0000-000000000001\n'+extra,encoding='utf-8')
        return file

    def test_inherited_provider_host_and_profile_cannot_override_the_private_environment(self):
        with tempfile.TemporaryDirectory() as directory,patch.dict(os.environ,{'SEPAY_API_BASE':'https://example.invalid','SEPAY_ENV':'production','SEPAY_PROFILE':'other'}):
            env=setup.private_environment(self.config(directory))
            self.assertNotIn('SEPAY_API_BASE',env)
            self.assertNotIn('SEPAY_ENV',env)
            self.assertNotIn('SEPAY_PROFILE',env)
            self.assertEqual('test-token-private',env['SEPAY_API_TOKEN'])

    def test_unknown_and_duplicate_keys_are_not_executed_or_loaded(self):
        for extra in ['SEPAY_API_BASE=https://example.invalid\n','SEPAY_API_TOKEN=second\n','OTHER=value\n']:
            with tempfile.TemporaryDirectory() as directory:
                with self.assertRaises(ValueError):setup.private_environment(self.config(directory,extra))

    def test_listener_forwards_to_exact_local_route_and_keeps_secrets_out_of_arguments(self):
        with tempfile.TemporaryDirectory() as directory:
            file=self.config(directory)
            with patch.object(sys,'argv',['tool','listen','--config',str(file),'--port','8086']),patch.object(setup,'sepay_cli',return_value='sepay'),patch.object(setup.subprocess,'call',return_value=0) as call:
                self.assertEqual(0,setup.main())
            args=call.call_args.args[0]
            self.assertIn('localhost:8086/api/payments/sepay/webhook',args)
            self.assertIn('sandbox',args)
            self.assertNotIn('test-token-private',' '.join(args))
            self.assertNotIn('test-hmac-private',' '.join(args))

    def test_gateway_keys_turn_online_payment_on_only_when_both_are_present(self):
        with tempfile.TemporaryDirectory() as directory:
            file=Path(directory)/'pg.env'
            self.assertEqual({},setup.gateway_environment(file))
            file.write_text('SEPAY_PG_MERCHANT_ID=SP-TEST-ABC123\n',encoding='utf-8')
            self.assertNotIn('SEPAY_PG_ENABLED',setup.gateway_environment(file))
            file.write_text('# sandbox\nSEPAY_PG_MERCHANT_ID=SP-TEST-ABC123\nSEPAY_PG_SECRET_KEY=spsk_test_private0001\n',encoding='utf-8')
            self.assertEqual({'SEPAY_PG_MERCHANT_ID':'SP-TEST-ABC123','SEPAY_PG_SECRET_KEY':'spsk_test_private0001','SEPAY_PG_ENABLED':'true'},setup.gateway_environment(file))

    def test_gateway_file_rejects_other_keys_duplicates_and_blank_values(self):
        for text in ['SEPAY_PG_ENABLED=true\n','SEPAY_PG_RETURN_URL=https://example.invalid\n','SEPAY_PG_SECRET_KEY=a\nSEPAY_PG_SECRET_KEY=b\n','SEPAY_PG_SECRET_KEY=\n','SEPAY_PG_SECRET_KEY=has space\n']:
            with tempfile.TemporaryDirectory() as directory:
                file=Path(directory)/'pg.env';file.write_text(text,encoding='utf-8')
                with self.assertRaises(ValueError):setup.gateway_environment(file)

    def test_run_passes_gateway_keys_only_through_the_child_environment(self):
        with tempfile.TemporaryDirectory() as directory:
            file=self.config(directory);pg=Path(directory)/'pg.env'
            pg.write_text('SEPAY_PG_MERCHANT_ID=SP-TEST-ABC123\nSEPAY_PG_SECRET_KEY=spsk_test_private0001\n',encoding='utf-8')
            with patch.object(sys,'argv',['tool','run','--config',str(file),'--gateway-config',str(pg)]),patch.object(setup.release,'prepare_run',return_value=(['java','-jar','app.jar'],{'SEPAY_PG_ENABLED':'false','PATH':'x'})),patch.object(setup.subprocess,'call',return_value=0) as call:
                self.assertEqual(0,setup.main())
            args=call.call_args.args[0];child=call.call_args.kwargs['env']
            self.assertEqual('true',child['SEPAY_PG_ENABLED'])
            self.assertEqual('spsk_test_private0001',child['SEPAY_PG_SECRET_KEY'])
            self.assertNotIn('spsk_test_private0001',' '.join(args))

    def test_run_does_not_need_the_legacy_qr_config_file(self):
        with tempfile.TemporaryDirectory() as directory:
            missing=Path(directory)/'absent.env';pg=Path(directory)/'pg.env'
            pg.write_text('SEPAY_PG_MERCHANT_ID=SP-TEST-ABC123\nSEPAY_PG_SECRET_KEY=spsk_test_private0001\n',encoding='utf-8')
            with patch.object(sys,'argv',['tool','run','--config',str(missing),'--gateway-config',str(pg),'--env-file',str(Path(directory)/'none')]),patch.object(setup.release,'prepare_run',return_value=(['java','-jar','app.jar'],{'PATH':'x'})),patch.object(setup.subprocess,'call',return_value=0) as call:
                self.assertEqual(0,setup.main())
            self.assertEqual('true',call.call_args.kwargs['env']['SEPAY_PG_ENABLED'])
            # The other actions still need the file, because they talk to the legacy QR/webhook account.
            with patch.object(sys,'argv',['tool','check','--config',str(missing)]),patch('sys.stderr'):
                self.assertEqual(1,setup.main())

    def test_run_reads_the_database_password_from_env_file_without_exposing_it(self):
        seen={}
        def prepare(jar,database,port):
            seen['password']=os.environ.get('DB_PASSWORD');return (['java','-jar','app.jar'],{'PATH':'x'})
        with tempfile.TemporaryDirectory() as directory:
            env_file=Path(directory)/'.env';env_file.write_text('# local\nDB_PASSWORD=env-file-private\nGOOGLE_CLIENT_SECRET=not-read-here\n',encoding='utf-8')
            with patch.dict(os.environ,{},clear=True),patch.object(sys,'argv',['tool','run','--config',str(Path(directory)/'absent.env'),'--gateway-config',str(Path(directory)/'none'),'--env-file',str(env_file)]),patch.object(setup.release,'prepare_run',side_effect=prepare),patch.object(setup.subprocess,'call',return_value=0) as call:
                self.assertEqual(0,setup.main())
                self.assertNotIn('GOOGLE_CLIENT_SECRET',os.environ)
            self.assertEqual('env-file-private',seen['password'])
            self.assertNotIn('env-file-private',' '.join(call.call_args.args[0]))

    def test_shell_database_password_wins_over_env_file(self):
        with tempfile.TemporaryDirectory() as directory:
            env_file=Path(directory)/'.env';env_file.write_text('DB_PASSWORD=from-file\n',encoding='utf-8')
            with patch.dict(os.environ,{'DB_PASSWORD':'from-shell'}):
                self.assertEqual({},setup.database_environment(env_file))


if __name__=='__main__':unittest.main()
